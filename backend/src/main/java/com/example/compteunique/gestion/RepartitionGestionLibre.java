package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.Adequation;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion.ContratIntrouvable;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;

/**
 * GL-01 (CU-525) : répartition d'un versement libre en gestion libre, décisions PO du 03/12/2026 :
 * <ul>
 * <li>trois choix : « Fonds en euros » (par défaut), « Selon ma répartition actuelle » (dernière répartition validée,
 * inchangée) ou « Nouvelle répartition » (devient la dernière répartition validée à la signature) ;</li>
 * <li>saisie en % (total 100 %) ou en € (total égal au montant versé) ; en %, les centimes restants vont au fonds en
 * euros s'il fait partie de la répartition, sinon à la plus grosse ligne (règle commune du projet) ;</li>
 * <li>minimum par support (paramètre) ; « actuelle » refusée si elle placerait moins que ce minimum sur un
 * support ;</li>
 * <li>supports éligibles au profil investisseur (CAT-01B), contrôlés de nouveau à chaque calcul (PER-03) ; non cotés
 * autorisés, sans quota ; support retiré du catalogue : « actuelle » impossible ;</li>
 * <li>profil non validé, ou interrupteur « repartition-gestion-libre » fermé : 100 % fonds en euros (CU-10, V5).</li>
 * </ul>
 * Rien n'est enregistré par le calcul : l'écran l'affiche au récapitulatif et la signature le refait.
 */
@Service
@Loggable
public class RepartitionGestionLibre {

	static final String INTERRUPTEUR = "repartition-gestion-libre";
	static final String TOTAL = "La répartition doit totaliser 100 %";
	static final String MINIMUM = "Le montant minimum par support est de %s €";
	static final String MINIMUM_ACTUELLE = "Avec ce montant, votre répartition actuelle placerait moins de %s € sur un "
			+ "support. Choisissez une nouvelle répartition ou augmentez le montant.";
	static final String SUPPORT_RETIRE = "Un support de votre répartition n'est plus disponible. Choisissez une "
			+ "nouvelle répartition.";
	static final String AUCUNE_ACTUELLE = "Vous n'avez pas encore de répartition : choisissez une nouvelle répartition.";
	static final String DOUBLON = "Chaque support ne peut figurer qu'une fois dans la répartition.";
	static final String PART_INVALIDE = "Indiquez pour chaque support une part positive, avec deux décimales au plus.";

	private static final BigDecimal CENT = new BigDecimal("100.00");
	private static final int ECHELLE = 2;

	/** Choix de la cliente pour un versement. */
	public enum Choix {
		FONDS_EUROS, ACTUELLE, NOUVELLE
	}

	/** Saisie de la nouvelle répartition : en % du versement ou en euros. */
	public enum Saisie {
		POURCENTAGE, MONTANT
	}

	/** Une ligne choisie : support et part (en % ou en €, selon la saisie). */
	public record LigneChoisie(String codeSupport, BigDecimal valeur) {
	}

	/** Demande de l'écran ; vide ou sans choix : fonds en euros. */
	public record Demande(Choix choix, Saisie saisie, List<LigneChoisie> lignes) {
	}

	/** Résultat : choix retenu et lignes en euros (avec leur part en %). */
	public record Repartition(Choix choix, List<LigneVersementLibre> lignes) {
	}

	/** Une ligne de la dernière répartition validée. */
	public record LigneActuelle(String codeSupport, String nom, BigDecimal partPct, boolean nonCote) {
	}

	/**
	 * Ce que l'étape de répartition affiche : interrupteur, profil validé (sinon fonds en euros seulement), minimum par
	 * support, dernière répartition validée et, si elle n'est plus possible, pourquoi.
	 */
	public record Etat(boolean active, boolean profilValide, BigDecimal minimumParSupport, List<LigneActuelle> actuelle,
			String actuelleIndisponible) {
	}

	/** Répartition refusée (400) ; supportIndisponible : un support a été retiré du catalogue. */
	public static class RepartitionRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final boolean supportIndisponible;

		public RepartitionRefusee(String message, boolean supportIndisponible) {
			super(message);
			this.supportIndisponible = supportIndisponible;
		}

		public boolean isSupportIndisponible() {
			return supportIndisponible;
		}

	}

	private final ContratGestionRepository contrats;
	private final ProfilClientService profils;
	private final SupportsEligibles supports;
	private final CatalogueService catalogue;
	private final Adequation adequation;
	private final ParametreGestionLibreRepository parametres;
	private final RepartitionLibreRepository repartitions;
	private final Fonctionnalites fonctionnalites;
	private final DateMetier dateMetier;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public RepartitionGestionLibre(ContratGestionRepository contrats, ProfilClientService profils,
			SupportsEligibles supports, CatalogueService catalogue, Adequation adequation,
			ParametreGestionLibreRepository parametres, RepartitionLibreRepository repartitions,
			Fonctionnalites fonctionnalites, DateMetier dateMetier) {
		this.contrats = contrats;
		this.profils = profils;
		this.supports = supports;
		this.catalogue = catalogue;
		this.adequation = adequation;
		this.parametres = parametres;
		this.repartitions = repartitions;
		this.fonctionnalites = fonctionnalites;
		this.dateMetier = dateMetier;
	}

	/** Étape de répartition d'un contrat en gestion libre. */
	@Transactional // CU-415 : la lecture du profil peut enregistrer « à revalider »
	public Etat etat(String numeroContrat) {
		ContratGestion contrat = contrat(numeroContrat);
		String profil = profil(contrat.getCustomerId());
		List<LigneActuelle> actuelle = repartitions.findByNumeroContratOrderByRang(numeroContrat).stream()
				.map(l -> ligneActuelle(l.getCodeSupport(), l.getPartPct())).toList();
		String indisponible = null;
		if (!actuelle.isEmpty() && profil != null) {
			Set<String> eligibles = eligibles(contrat.getProduit(), profil);
			List<String> horsListe = actuelle.stream().map(LigneActuelle::codeSupport)
					.filter(code -> !FondsEuros.est(code) && !eligibles.contains(code)).toList();
			if (horsListe.stream().anyMatch(this::retire)) {
				indisponible = SUPPORT_RETIRE;
			} else if (!horsListe.isEmpty()) {
				indisponible = Adequation.SUPPORT_INADAPTE;
			}
		}
		return new Etat(active(), profil != null, minimum(), actuelle, indisponible);
	}

	/**
	 * Répartition du versement selon le choix de la cliente ; refus ({@link RepartitionRefusee}, inadapté) sinon.
	 * CU-567 : un refus n'annule pas la transaction de l'appelant, la signature enregistre alors l'abandon du versement.
	 */
	@Transactional(noRollbackFor = { RepartitionRefusee.class, SupportInadapte.class }) // CU-415 : le profil lu peut passer « à revalider »
	public Repartition repartir(String numeroContrat, BigDecimal montant, Demande demande) {
		ContratGestion contrat = contrat(numeroContrat);
		return repartir(contrat, profil(contrat.getCustomerId()), montant, demande, true);
	}

	/**
	 * CU-528 : même répartition pour le premier versement, avant la création du contrat (« actuelle » impossible). Un
	 * refus n'annule pas la transaction de l'appelant : la souscription l'enregistre et affiche son message. tracer :
	 * faux pour un simple affichage, un support inadapté n'est alors pas tracé comme une opération refusée.
	 */
	@Transactional(noRollbackFor = { RepartitionRefusee.class, SupportInadapte.class })
	public Repartition repartirAvantContrat(ProfilKyc kyc, Produit produit, BigDecimal montant, Demande demande,
			boolean tracer) {
		if (demande != null && demande.choix() == Choix.ACTUELLE) {
			throw new RepartitionRefusee(AUCUNE_ACTUELLE, false);
		}
		ContratGestion futur = new ContratGestion(null, kyc.getCustomerId(), produit, null, ModeGestion.LIBRE, null,
				dateMetier.maintenant().toOffsetDateTime());
		return repartir(futur, kyc.getProfilInvestisseur(), montant, demande, tracer);
	}

	private Repartition repartir(ContratGestion contrat, String profil, BigDecimal montant, Demande demande,
			boolean tracer) {
		Choix choix = demande == null || demande.choix() == null ? Choix.FONDS_EUROS : demande.choix();
		if (!active() || profil == null || choix == Choix.FONDS_EUROS) {
			return new Repartition(Choix.FONDS_EUROS,
					List.of(new LigneVersementLibre(FondsEuros.CODE, montant, false, CENT)));
		}
		BigDecimal minimum = minimum();
		List<LigneVersementLibre> lignes;
		if (choix == Choix.ACTUELLE) {
			List<RepartitionLibre> actuelle = repartitions
					.findByNumeroContratOrderByRang(contrat.getNumeroContrat());
			if (actuelle.isEmpty()) {
				throw new RepartitionRefusee(AUCUNE_ACTUELLE, false);
			}
			controlerSupports(contrat, profil, actuelle.stream().map(RepartitionLibre::getCodeSupport).toList(), tracer);
			lignes = selonParts(montant, actuelle.stream().map(RepartitionLibre::getCodeSupport).toList(),
					actuelle.stream().map(RepartitionLibre::getPartPct).toList());
			if (lignes.stream().anyMatch(l -> l.montant().compareTo(minimum) < 0)) {
				throw new RepartitionRefusee(String.format(MINIMUM_ACTUELLE, euros(minimum)), false);
			}
		} else {
			lignes = nouvelle(montant, demande, minimum);
			controlerSupports(contrat, profil, lignes.stream().map(LigneVersementLibre::codeIsin).toList(), tracer);
		}
		return new Repartition(choix, lignes);
	}

	/** Signature d'un versement fait avec « Nouvelle répartition » : elle devient la dernière répartition validée. */
	@Transactional
	public void valider(String numeroContrat, List<LigneVersementLibre> lignes) {
		OffsetDateTime maintenant = dateMetier.maintenant().toOffsetDateTime();
		repartitions.supprimer(numeroContrat);
		for (int i = 0; i < lignes.size(); i++) {
			LigneVersementLibre ligne = lignes.get(i);
			repartitions.save(new RepartitionLibre(numeroContrat, i, ligne.codeIsin(), ligne.partPct(), maintenant));
		}
	}

	/** Minimum par support en vigueur (paramètre). */
	@Transactional(readOnly = true)
	public BigDecimal minimum() {
		return parametres.findById(ParametreGestionLibre.UNIQUE).map(ParametreGestionLibre::getMinimumParSupport)
				.orElseThrow(() -> new IllegalStateException("Paramètre de la gestion libre absent"));
	}

	/**
	 * Montants d'une répartition en % : chaque ligne arrondie au centime inférieur, les centimes restants au fonds en
	 * euros s'il en fait partie, sinon à la plus grosse ligne (la première en cas d'égalité).
	 */
	static List<BigDecimal> partager(BigDecimal total, List<String> codes, List<BigDecimal> parts, BigDecimal base) {
		List<BigDecimal> montants = new ArrayList<>();
		for (BigDecimal part : parts) {
			montants.add(total.multiply(part).divide(base, ECHELLE, RoundingMode.DOWN));
		}
		BigDecimal reste = total.subtract(montants.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
		if (reste.signum() != 0) {
			int cible = codes.indexOf(FondsEuros.CODE);
			if (cible < 0) {
				// La plus grosse ligne de la saisie (part en %, ou montant en € pour calculer les parts en %).
				cible = 0;
				for (int i = 1; i < parts.size(); i++) {
					if (parts.get(i).compareTo(parts.get(cible)) > 0) {
						cible = i;
					}
				}
			}
			montants.set(cible, montants.get(cible).add(reste));
		}
		return montants;
	}

	private List<LigneVersementLibre> selonParts(BigDecimal montant, List<String> codes, List<BigDecimal> parts) {
		List<BigDecimal> montants = partager(montant, codes, parts, CENT);
		List<LigneVersementLibre> lignes = new ArrayList<>();
		for (int i = 0; i < codes.size(); i++) {
			lignes.add(new LigneVersementLibre(codes.get(i), montants.get(i), nonCote(codes.get(i)), parts.get(i)));
		}
		return lignes;
	}

	private List<LigneVersementLibre> nouvelle(BigDecimal montant, Demande demande, BigDecimal minimum) {
		List<LigneChoisie> choisies = lignesValides(demande);
		List<String> codes = choisies.stream().map(LigneChoisie::codeSupport).toList();
		List<BigDecimal> valeurs = choisies.stream().map(l -> l.valeur().setScale(ECHELLE)).toList();
		BigDecimal somme = valeurs.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
		boolean enEuros = demande.saisie() == Saisie.MONTANT;
		if (somme.compareTo(enEuros ? montant : CENT) != 0) {
			throw new RepartitionRefusee(TOTAL, false);
		}
		List<LigneVersementLibre> lignes = enEuros ? selonMontants(montant, codes, valeurs)
				: selonParts(montant, codes, valeurs);
		if (lignes.stream().anyMatch(l -> l.montant().compareTo(minimum) < 0)) {
			throw new RepartitionRefusee(String.format(MINIMUM, euros(minimum)), false);
		}
		return lignes;
	}

	/** Lignes saisies : au moins une, chaque part positive avec deux décimales au plus, chaque support une seule fois. */
	private static List<LigneChoisie> lignesValides(Demande demande) {
		List<LigneChoisie> choisies = demande.lignes() == null ? List.of() : demande.lignes();
		if (choisies.isEmpty()) {
			throw new RepartitionRefusee(TOTAL, false);
		}
		Set<String> vus = new HashSet<>();
		for (LigneChoisie l : choisies) {
			if (!partValide(l)) {
				throw new RepartitionRefusee(PART_INVALIDE, false);
			}
			if (!vus.add(l.codeSupport())) {
				throw new RepartitionRefusee(DOUBLON, false);
			}
		}
		return choisies;
	}

	private static boolean partValide(LigneChoisie l) {
		return l != null && l.codeSupport() != null && l.valeur() != null && l.valeur().signum() > 0
				&& l.valeur().stripTrailingZeros().scale() <= ECHELLE;
	}

	/** Saisie en euros : montants tels quels, parts en % calculées (centièmes restants selon la règle commune). */
	private List<LigneVersementLibre> selonMontants(BigDecimal montant, List<String> codes, List<BigDecimal> valeurs) {
		List<BigDecimal> parts = partager(CENT, codes, valeurs, montant);
		List<LigneVersementLibre> lignes = new ArrayList<>();
		for (int i = 0; i < codes.size(); i++) {
			lignes.add(new LigneVersementLibre(codes.get(i), valeurs.get(i), nonCote(codes.get(i)), parts.get(i)));
		}
		return lignes;
	}

	/**
	 * Supports retirés du catalogue refusés (message de la story), puis chaque unité de compte contrôlée de nouveau au
	 * profil en vigueur (PER-03, refus tracé : « Ce support ne correspond pas à votre profil »).
	 */
	private void controlerSupports(ContratGestion contrat, String profil, List<String> codes, boolean tracer) {
		if (codes.stream().anyMatch(code -> !FondsEuros.est(code) && retire(code))) {
			throw new RepartitionRefusee(SUPPORT_RETIRE, true);
		}
		if (!tracer) {
			Set<String> eligibles = eligibles(contrat.getProduit(), profil);
			if (codes.stream().anyMatch(code -> !FondsEuros.est(code) && !eligibles.contains(code))) {
				throw new SupportInadapte();
			}
			return;
		}
		for (String code : codes) {
			if (!FondsEuros.est(code)) {
				adequation.controler(contrat.getCustomerId(), contrat.getProduit(), profil, code, "VERSEMENT");
			}
		}
	}

	private Set<String> eligibles(Produit produit, String profil) {
		Set<String> codes = new HashSet<>();
		supports.lister(produit, profil).forEach(s -> codes.add(s.codeIsin()));
		return codes;
	}

	private LigneActuelle ligneActuelle(String code, BigDecimal part) {
		if (FondsEuros.est(code)) {
			return new LigneActuelle(code, "Fonds en euros", part, false);
		}
		Optional<SupportUc> support = catalogue.support(code);
		return new LigneActuelle(code, support.map(SupportUc::nom).orElse(code), part,
				support.map(s -> !s.cote()).orElse(false));
	}

	/** Support absent du catalogue ou retiré. */
	private boolean retire(String code) {
		return catalogue.support(code).map(SupportUc::retire).orElse(true);
	}

	private boolean nonCote(String code) {
		return !FondsEuros.est(code) && catalogue.support(code).map(s -> !s.cote()).orElse(false);
	}

	private ContratGestion contrat(String numeroContrat) {
		return contrats.findByNumeroContrat(numeroContrat).orElseThrow(ContratIntrouvable::new);
	}

	private String profil(UUID customerId) {
		return profils.profilValide(customerId).map(ProfilKyc::getProfilInvestisseur).orElse(null);
	}

	/** Interrupteur de la répartition en gestion libre ; fermé : 100 % fonds en euros. */
	public boolean active() {
		return Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR));
	}

	private static String euros(BigDecimal montant) {
		return montant.stripTrailingZeros().scale() <= 0 ? montant.setScale(0, RoundingMode.UNNECESSARY).toPlainString()
				: montant.setScale(ECHELLE).toPlainString().replace('.', ',');
	}

}
