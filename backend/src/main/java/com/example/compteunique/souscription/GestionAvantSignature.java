package com.example.compteunique.souscription;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ChoixRefuse;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.gestion.ModeDeGestion.Mandat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.Demande;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.Repartition;
import com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.souscription.GestionRefusee.EtapeACorriger;

/**
 * SOU-02 (CU-528, PO 22/12/2026) : mode de gestion et supports choisis avant la signature. Les règles restent celles du
 * module Gestion (PER-07, AV-07, GL-01) ; ici, le choix est gardé avec la souscription, contrôlé pour son montant, puis
 * appliqué au contrat à la signature. Sans choix : gestion pilotée au profil par défaut.
 * <p>
 * Pas de {@code @Transactional} ici : un refus qui traverserait cette annotation annulerait la transaction de la
 * signature, et la cliente recevrait une erreur technique à la place du message.
 */
@Service
@Loggable
public class GestionAvantSignature {

	static final String MODE_REQUIS = "Choisissez un mode de gestion.";
	private static final int ECHELLE = 2;
	private static final String NOM_FONDS_EUROS = "Fonds en euros";
	private static final Demande TOUT_FONDS_EUROS = new Demande(Choix.FONDS_EUROS, null, null);

	/** Choix de la cliente ; profil vide en gestion libre, répartition vide hors gestion libre. */
	public record DemandeGestion(ModeGestion mode, ProfilGestion profil, Demande repartition) {
	}

	/** Ce que la signature appliquerait maintenant ; version : comparée à celle du récapitulatif vu par la cliente. */
	public record Proposition(ModeGestion mode, ProfilGestion profil, Choix choix, List<LigneVersementLibre> lignes,
			String version) {
	}

	/** Une ligne de la répartition du premier versement, au récapitulatif. */
	public record LigneRepartition(String codeSupport, String nom, boolean nonCote, BigDecimal partPct,
			BigDecimal montant) {
	}

	/** Règles affichées pendant le choix. */
	public record Regles(String profilInvestisseur, Mandat mandat, boolean repartitionActive,
			BigDecimal minimumParSupport) {
	}

	/**
	 * Gestion de la souscription en cours. choisieLe vide : pas encore choisie (par défaut). refus : pourquoi ce choix ne
	 * convient plus (montant, profil, support), avec l'étape à corriger.
	 */
	public record Vue(ModeGestion mode, ProfilGestion profil, OffsetDateTime choisieLe, Demande repartitionChoisie,
			List<LigneRepartition> repartition, String version, String refus, EtapeACorriger etapeACorriger,
			Regles regles) {
	}

	private final ModeDeGestion gestion;
	private final RepartitionGestionLibre libre;
	private final RepartitionChoisieRepository repartitions;
	private final ControleConformite conformite;
	private final CatalogueService catalogue;
	private final DateMetier dateMetier;

	public GestionAvantSignature(ModeDeGestion gestion, RepartitionGestionLibre libre,
			RepartitionChoisieRepository repartitions, ControleConformite conformite, CatalogueService catalogue,
			DateMetier dateMetier) {
		this.gestion = gestion;
		this.libre = libre;
		this.repartitions = repartitions;
		this.conformite = conformite;
		this.catalogue = catalogue;
		this.dateMetier = dateMetier;
	}

	/** Gestion affichée par le tunnel ; signée : le seul choix enregistré, sans recalcul. */
	public Vue vue(Souscription s, Optional<ProfilKyc> profil) {
		if (s.estSignee() || profil.isEmpty()) {
			return s.getModeGestion() == null ? null
					: new Vue(s.getModeGestion(), s.getProfilGestion(), s.getGestionChoisieLe(), null, List.of(), null,
							null, null, null);
		}
		ProfilKyc kyc = profil.get();
		DemandeGestion choix = choix(s, kyc);
		Regles regles = new Regles(kyc.getProfilInvestisseur(), gestion.mandat(s.getProduit()), libre.active(),
				libre.minimum());
		try {
			Proposition p = proposer(s, choix, kyc, false);
			return new Vue(choix.mode(), choix.profil(), s.getGestionChoisieLe(), choix.repartition(),
					p.lignes().stream().map(this::ligne).toList(), p.version(), null, null, regles);
		} catch (GestionRefusee refus) {
			return new Vue(choix.mode(), choix.profil(), s.getGestionChoisieLe(), choix.repartition(), List.of(), null,
					refus.getMessage(), refus.getEtape(), regles);
		}
	}

	/** Répartition du versement selon le choix enregistré ; {@link GestionRefusee} s'il ne convient pas ou plus. */
	public Proposition proposer(Souscription s, ProfilKyc kyc) {
		return proposer(s, choix(s, kyc), kyc, true);
	}

	/** Demande contrôlée pour le montant de la souscription, telle qu'elle sera enregistrée. */
	public DemandeGestion controler(Souscription s, DemandeGestion demande, ProfilKyc kyc) {
		if (demande.mode() == null) {
			throw new GestionRefusee(HttpStatus.BAD_REQUEST, MODE_REQUIS, EtapeACorriger.GESTION, "MODE_MANQUANT");
		}
		if (demande.mode() != ModeGestion.LIBRE) {
			DemandeGestion choix = new DemandeGestion(demande.mode(), demande.profil() != null ? demande.profil()
					: gestion.profilParDefaut(kyc.getProfilInvestisseur()), null);
			proposer(s, choix, kyc, true);
			return choix;
		}
		DemandeGestion choix = new DemandeGestion(ModeGestion.LIBRE, null,
				demande.repartition() == null ? TOUT_FONDS_EUROS : demande.repartition());
		if (proposer(s, choix, kyc, true).choix() == Choix.FONDS_EUROS) {
			return new DemandeGestion(ModeGestion.LIBRE, null, TOUT_FONDS_EUROS);
		}
		Demande saisie = choix.repartition();
		return new DemandeGestion(ModeGestion.LIBRE, null,
				new Demande(Choix.NOUVELLE, saisie.saisie() == null ? Saisie.POURCENTAGE : saisie.saisie(),
						saisie.lignes().stream()
								.map(l -> new LigneChoisie(l.codeSupport(), l.valeur().setScale(ECHELLE))).toList()));
	}

	/** Vrai si ce choix est déjà celui de la souscription (gestion pilotée par défaut confirmée comprise). */
	public boolean inchange(Souscription s, DemandeGestion choix, ProfilKyc kyc) {
		return choix.equals(choix(s, kyc));
	}

	/** Garde le choix et sa date ; la répartition remplace la précédente. */
	public void enregistrer(Souscription s, DemandeGestion choix) {
		Demande repartition = choix.repartition();
		s.choisirGestion(choix.mode(), choix.profil(), repartition == null ? null : repartition.choix(),
				repartition == null ? null : repartition.saisie(), dateMetier.maintenant().toOffsetDateTime());
		repartitions.supprimer(s.getId());
		if (repartition != null && repartition.lignes() != null) {
			for (int rang = 0; rang < repartition.lignes().size(); rang++) {
				LigneChoisie l = repartition.lignes().get(rang);
				repartitions.save(new RepartitionChoisie(s.getId(), rang, l.codeSupport(), l.valeur()));
			}
		}
	}

	/** Signature : contrat créé dans le mode choisi, ordres du premier versement, dernière répartition validée. */
	public void creerContrat(String numero, Souscription s, ProfilKyc kyc, Proposition p) {
		gestion.initialiser(numero, s.getCustomerId(), s.getProduit(), kyc.getReponses().anneeDepartRetraite(),
				kyc.getProfilInvestisseur(), p.mode(), p.profil());
		gestion.passerVersementLibre(numero, ContratsSouscrits.idPremierVersement(numero), p.lignes());
		if (p.choix() == Choix.NOUVELLE) {
			libre.valider(numero, p.lignes());
		}
	}

	/**
	 * CU-705 (PO, 25/12/2026) : premier contrat du produit : l'accord déjà obtenu pour ses supports vaut (vide) ; ensuite,
	 * chaque souscription a le sien (son identifiant).
	 */
	public Long porteeDesSupports(Souscription s) {
		return gestion.contratsDe(s.getCustomerId()).stream().anyMatch(c -> c.produit() == s.getProduit()) ? s.getId()
				: null;
	}

	/** Vrai si la demande place une part du versement sur des unités de compte choisies par la cliente. */
	static boolean avecUnitesDeCompte(DemandeGestion demande) {
		return demande.mode() == ModeGestion.LIBRE && demande.repartition() != null
				&& demande.repartition().choix() == Choix.NOUVELLE && demande.repartition().lignes() != null
				&& demande.repartition().lignes().stream().anyMatch(l -> l != null && !FondsEuros.est(l.codeSupport()));
	}

	/** CU-348 : sans contrôle favorable des supports (PPE en attente, gel des avoirs, sans réponse), aucune UC. */
	static void exigerSupportsAccordes(Optional<Verdict> verdict) {
		if (verdict.map(Verdict::poursuivre).orElse(false)) {
			return;
		}
		String message = verdict.map(Verdict::message).orElse(null);
		throw new GestionRefusee(HttpStatus.CONFLICT, message == null ? ControleConformite.SANS_RESULTAT : message,
				EtapeACorriger.SUPPORTS, verdict.map(v -> v.statut().name()).orElse("SUPPORTS_NON_CONTROLES"));
	}

	private DemandeGestion choix(Souscription s, ProfilKyc kyc) {
		if (s.getModeGestion() == null) {
			return new DemandeGestion(ModeGestion.PILOTEE, gestion.profilParDefaut(kyc.getProfilInvestisseur()), null);
		}
		if (s.getModeGestion() != ModeGestion.LIBRE) {
			return new DemandeGestion(s.getModeGestion(), s.getProfilGestion(), null);
		}
		if (s.getChoixRepartition() != Choix.NOUVELLE) {
			return new DemandeGestion(ModeGestion.LIBRE, null, TOUT_FONDS_EUROS);
		}
		return new DemandeGestion(ModeGestion.LIBRE, null, new Demande(Choix.NOUVELLE, s.getSaisieRepartition(),
				repartitions.findBySouscriptionIdOrderByRang(s.getId()).stream()
						.map(l -> new LigneChoisie(l.getCodeSupport(), l.getValeur())).toList()));
	}

	private Proposition proposer(Souscription s, DemandeGestion choix, ProfilKyc kyc, boolean tracer) {
		Produit produit = s.getProduit();
		try {
			if (choix.mode() != ModeGestion.LIBRE) {
				return proposition(choix.mode(), choix.profil(), null,
						gestion.repartirAvantContrat(kyc, produit, choix.mode(), choix.profil(), s.getMontant()));
			}
			Repartition r = libre.repartirAvantContrat(kyc, produit, s.getMontant(), choix.repartition(), tracer);
			if (r.lignes().stream().anyMatch(l -> !FondsEuros.est(l.codeIsin()))) {
				exigerSupportsAccordes(conformite.etatProposition(s.getCustomerId(), produit, porteeDesSupports(s)));
			}
			return proposition(ModeGestion.LIBRE, null, r.choix(), r.lignes());
		} catch (ChoixRefuse | AllocationImpossible refus) {
			throw new GestionRefusee(HttpStatus.UNPROCESSABLE_CONTENT, refus.getMessage(), EtapeACorriger.GESTION,
					"GESTION_REFUSEE");
		} catch (RepartitionRefusee refus) {
			throw new GestionRefusee(HttpStatus.UNPROCESSABLE_CONTENT, refus.getMessage(), EtapeACorriger.SUPPORTS,
					"REPARTITION_REFUSEE");
		} catch (SupportInadapte refus) {
			throw new GestionRefusee(HttpStatus.UNPROCESSABLE_CONTENT, refus.getMessage(),
					choix.mode() == ModeGestion.LIBRE ? EtapeACorriger.SUPPORTS : EtapeACorriger.GESTION,
					"SUPPORT_INADAPTE");
		}
	}

	private static Proposition proposition(ModeGestion mode, ProfilGestion profil, Choix choix,
			List<LigneVersementLibre> lignes) {
		String contenu = mode + "|" + profil + "|" + lignes.stream()
				.map(l -> l.codeIsin() + ":" + l.montant().setScale(ECHELLE).toPlainString())
				.collect(Collectors.joining("|"));
		return new Proposition(mode, profil, choix, lignes,
				UUID.nameUUIDFromBytes(contenu.getBytes(StandardCharsets.UTF_8)).toString());
	}

	private LigneRepartition ligne(LigneVersementLibre l) {
		String nom = FondsEuros.est(l.codeIsin()) ? NOM_FONDS_EUROS
				: catalogue.support(l.codeIsin()).map(SupportUc::nom).orElse(l.codeIsin());
		return new LigneRepartition(l.codeIsin(), nom, l.nonCote(), l.partPct(), l.montant());
	}

}
