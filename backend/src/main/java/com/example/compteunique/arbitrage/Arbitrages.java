package com.example.compteunique.arbitrage;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.Adequation;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.catalogue.SupportsEligibles.SupportEligible;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratVersement;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.DemandeInvalide;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.ordres.OrdresService.Enregistrement;
import com.example.compteunique.ordres.OrdresService.MontantInsuffisant;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.ordres.StatutOrdre;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;

/**
 * AV-08 (CU-339) et PER-12 (CU-319) : arbitrage d'un contrat de la cliente connectée, un seul parcours pour les deux
 * produits (le produit est celui du contrat). Décisions PO du 21/12/2026 :
 * <ul>
 * <li>gestion libre seulement ; gratuit ; un support de départ (tout support détenu, même retiré ou inadapté) et un
 * support d'arrivée (fonds en euros, ou UC éligible au produit et au profil, contrôlée de nouveau à la validation) ;</li>
 * <li>minimum par support de la gestion libre (50 €) ; s'il resterait moins que ce minimum, tout arbitrer ; « Tout
 * arbitrer » porte sur le montant disponible, toujours possible même sous le minimum (en parts depuis une UC sans ordre
 * en cours) ;</li>
 * <li>vers une UC : profil validé, puis contrôle PPE (CU-348), puis adéquation ; vers le fonds en euros : toujours ;</li>
 * <li>confirmation sur récapitulatif, sans code SMS ; heure limite, doublons et montant disponible : module Ordres.</li>
 * </ul>
 */
@Service
@Loggable
public class Arbitrages {

	static final String INTERRUPTEUR = "arbitrage";

	static final String INDISPONIBLE = "Les arbitrages sur votre contrat seront bientôt disponibles.";
	static final String CONTRAT_INACCESSIBLE = "Ce contrat n'est pas accessible.";
	static final String DEMANDE_INCOMPLETE = "Demande incomplète : choisissez un support de départ, un support "
			+ "d'arrivée et un montant.";
	static final String MEME_SUPPORT = "Choisissez un support d'arrivée différent du support de départ.";
	static final String RESERVE_LIBRE = "L'arbitrage est réservé à la gestion libre. En gestion pilotée ou sous mandat, "
			+ "votre épargne est arbitrée pour vous : pour arbitrer vous-même, changez de mode de gestion.";
	static final String NON_DETENU = "Ce support de départ n'est pas détenu sur votre contrat.";
	static final String ARRIVEE_INDISPONIBLE = "Ce support n'est plus proposé : choisissez un autre support d'arrivée.";
	static final String PROFIL_A_VALIDER = "Votre profil doit être validé pour investir en unités de compte";
	static final String MONTANT_INVALIDE = "Saisissez un montant en euros et centimes.";
	static final String MINIMUM = "Le montant minimum par support est de %s €";
	static final String DISPONIBLE = "Montant disponible : %s €";
	static final String RESTE = "Il vous resterait moins de %s € sur ce support : arbitrez la totalité.";
	static final String DEJA_ENVOYEE = "Cette demande a déjà été envoyée avec d'autres informations : recommencez "
			+ "votre arbitrage.";

	/** CU-543 : code lisible de chaque refus, pour le champ motif de la ligne « arbitrage refusé ». */
	private static final Map<String, String> MOTIFS = Map.ofEntries(Map.entry(INDISPONIBLE, "FONCTION_INDISPONIBLE"),
			Map.entry(CONTRAT_INACCESSIBLE, "CONTRAT_INACCESSIBLE"), Map.entry(DEMANDE_INCOMPLETE, "DEMANDE_INCOMPLETE"),
			Map.entry(MEME_SUPPORT, "MEME_SUPPORT"), Map.entry(RESERVE_LIBRE, "GESTION_NON_LIBRE"),
			Map.entry(NON_DETENU, "SUPPORT_NON_DETENU"), Map.entry(ARRIVEE_INDISPONIBLE, "SUPPORT_RETIRE"),
			Map.entry(PROFIL_A_VALIDER, "PROFIL_NON_VALIDE"), Map.entry(MONTANT_INVALIDE, "MONTANT_INVALIDE"),
			Map.entry(Adequation.SUPPORT_INADAPTE, "SUPPORT_INADAPTE"), Map.entry(DEJA_ENVOYEE, "DOUBLON_DIFFERENT"));

	private static final String NOM_FONDS_EUROS = "Fonds en euros";
	private static final Map<Produit, String> DELAIS = Map.of(Produit.AV, "sous 3 jours ouvrés", Produit.PER,
			"sous 3 à 6 jours ouvrés");
	/**
	 * Décisions PO du 22/12/2026 : départ ou arrivée dont la VL n'est pas quotidienne (périodicité du catalogue). Rythmes
	 * du plus fréquent au moins fréquent : le délai affiché est celui du moins fréquent des deux supports.
	 */
	private static final List<String> RYTHMES_NON_QUOTIDIENS = List.of("hebdomadaire", "bimensuelle", "mensuelle");
	static final String DELAI_VL = "selon la prochaine valeur liquidative (%s)";
	private static final Map<StatutOrdre, String> STATUTS = Map.of(StatutOrdre.DEMANDE, "demandé", StatutOrdre.EN_COURS,
			"en cours", StatutOrdre.EXECUTE, "exécuté", StatutOrdre.REJETE, "rejeté", StatutOrdre.ANNULE, "annulé");
	private static final int ECHELLE = 2;

	/** Un support détenu : encours, montant disponible (hors ordres en cours) et s'il a un ordre en cours. */
	public record SupportDepart(String codeSupport, String nom, boolean fondsEuros, BigDecimal encours,
			BigDecimal disponible, boolean ordreEnCours) {
	}

	/**
	 * Étape « saisie » : ouvert seulement en gestion libre. Arrivées : UC éligibles (le fonds en euros, toujours
	 * possible, est ajouté par l'écran) ; vides avec leur raison (profil, PPE) si aucune UC n'est possible.
	 */
	public record Preparation(String numeroContrat, Produit produit, ModeGestion mode, boolean ouvert,
			BigDecimal minimum, LocalDate dateExecutionPrevue, String delai, String codeFondsEuros,
			List<SupportDepart> departs, List<SupportEligible> arrivees, String messageArrivees) {
	}

	/** Saisie : montant en euros, ou « Tout arbitrer » (montant vide). */
	public record Demande(UUID id, String numeroContrat, String supportDepart, String supportArrivee,
			BigDecimal montant, boolean totalite) {
	}

	/**
	 * Récapitulatif (statut vide, rien n'est enregistré) ou confirmation (statut de l'ordre). estimation : une UC est
	 * vendue, le montant sera connu à la valeur liquidative ; ordreEnCours : « Tout arbitrer » sur le disponible alors
	 * qu'un ordre est déjà en cours sur le support (un petit reste est possible) ; aPartirDu : une VL n'est pas
	 * quotidienne, la date d'exécution prévue s'affiche « à partir du ».
	 */
	public record Vue(UUID id, String numeroContrat, Produit produit, String supportDepart, String nomDepart,
			String supportArrivee, String nomArrivee, BigDecimal montant, boolean estimation, boolean totalite,
			boolean ordreEnCours, BigDecimal frais, LocalDate dateExecutionPrevue, String delai, String statut,
			boolean aPartirDu) {
	}

	/** Une ligne de « Mes arbitrages » (suivi) : montant estimé, puis réel une fois connu. */
	public record ArbitrageSuivi(UUID id, String supportDepart, String nomDepart, String supportArrivee,
			String nomArrivee, BigDecimal montant, boolean estimation, String statut, OffsetDateTime demandeLe,
			LocalDate dateExecutionPrevue, LocalDate dateValeur, String motif, boolean achatAVenir, boolean aPartirDu) {
	}

	/** Contrôles réussis : l'ordre à passer (euros ou parts) et ce que le récapitulatif affiche. */
	private record Controle(ContratVersement contrat, BigDecimal montant, BigDecimal parts, BigDecimal estime,
			boolean ordreEnCours) {
	}

	private final Fonctionnalites fonctionnalites;
	private final CompteService comptes;
	private final ModeDeGestion gestion;
	private final OrdresService ordres;
	private final PositionsContrat positions;
	private final CatalogueService catalogue;
	private final SupportsEligibles eligibles;
	private final Adequation adequation;
	private final ProfilClientService profils;
	private final ControleConformite conformite;
	private final RepartitionGestionLibre libre;
	private final DemandeArbitrageRepository demandes;
	private final OrdresExecutes executions;
	private final DateMetier dateMetier;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public Arbitrages(Fonctionnalites fonctionnalites, CompteService comptes, ModeDeGestion gestion,
			OrdresService ordres, PositionsContrat positions, CatalogueService catalogue, SupportsEligibles eligibles,
			Adequation adequation, ProfilClientService profils, ControleConformite conformite,
			RepartitionGestionLibre libre, DemandeArbitrageRepository demandes, OrdresExecutes executions,
			DateMetier dateMetier) {
		this.fonctionnalites = fonctionnalites;
		this.comptes = comptes;
		this.gestion = gestion;
		this.ordres = ordres;
		this.positions = positions;
		this.catalogue = catalogue;
		this.eligibles = eligibles;
		this.adequation = adequation;
		this.profils = profils;
		this.conformite = conformite;
		this.libre = libre;
		this.demandes = demandes;
		this.executions = executions;
		this.dateMetier = dateMetier;
	}

	/**
	 * Étape « saisie » d'un contrat de la cliente connectée. Transaction en écriture : la lecture du profil peut
	 * enregistrer « à revalider » (CU-415), le contrôle PPE et le rapport d'adéquation sont enregistrés (CU-348).
	 */
	@Transactional
	public Preparation preparer(String jetonSession, String numeroContrat) {
		exigerOuvert();
		Compte compte = comptes.compteCourant(jetonSession);
		ContratVersement contrat = contrat(compte, numeroContrat);
		Produit produit = contrat.produit();
		boolean ouvert = contrat.mode() == ModeGestion.LIBRE;
		List<SupportDepart> departs = new ArrayList<>();
		List<SupportEligible> arrivees = List.of();
		String messageArrivees = null;
		if (ouvert) {
			positions.encoursParSupport(contrat.numeroContrat()).forEach((code, encours) -> {
				if (encours.signum() > 0) {
					BigDecimal disponible = ordres.montantDisponible(contrat.numeroContrat(), code);
					departs.add(new SupportDepart(code, nom(code), FondsEuros.est(code), encours, disponible,
							disponible.compareTo(encours) < 0));
				}
			});
			departs.sort(Comparator.comparing((SupportDepart d) -> !d.fondsEuros()).thenComparing(SupportDepart::nom));
			String profil = profils.profilValide(compte.getCustomerId()).map(ProfilKyc::getProfilInvestisseur)
					.orElse(null);
			Verdict verdict = profil == null ? null : conformite.controlerProposition(compte.getCustomerId(), produit);
			if (profil == null) {
				messageArrivees = PROFIL_A_VALIDER;
			} else if (!verdict.poursuivre()) {
				messageArrivees = verdict.message();
			} else {
				arrivees = eligibles.lister(produit, profil);
				adequation.rapporter(compte.getCustomerId(), produit, profil, arrivees);
			}
		}
		return new Preparation(contrat.numeroContrat(), produit, contrat.mode(), ouvert, libre.minimum(),
				ordres.dateExecutionPrevue(), DELAIS.get(produit), FondsEuros.CODE, departs, arrivees,
				messageArrivees);
	}

	/**
	 * Récapitulatif : tous les contrôles de la validation, sans rien enregistrer. Un refus garde ce que les contrôles ont
	 * enregistré (profil « à revalider », contrôle PPE à décider par un responsable).
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "arbitrage saisi", messageEchec = "arbitrage refusé")
	public Vue recapituler(String jetonSession, Demande demande) {
		Activite.sansLigne(); // l'action est la validation ; seul un refus a sa ligne (comme le versement)
		try {
			Compte compte = comptes.compteCourant(jetonSession);
			Controle controle = controler(compte, demande);
			return vue(demande.id(), controle.contrat(), demande, controle, ordres.dateExecutionPrevue(), null);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	/**
	 * Validation : mêmes contrôles qu'au récapitulatif, puis l'ordre ARBITRAGE et la demande dans une seule transaction.
	 * Même demande reçue deux fois : renvoyée telle quelle ; même identifiant avec une autre demande : refus. La date
	 * d'exécution affichée est celle de l'ordre (12 h a pu passer depuis le récapitulatif).
	 */
	@Transactional
	@LogMetier(message = "arbitrage demandé", messageEchec = "arbitrage refusé")
	public Vue demander(String jetonSession, Demande demande) {
		try {
			return demanderControle(jetonSession, demande);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Vue demanderControle(String jetonSession, Demande demande) {
		exigerOuvert();
		exigerComplete(demande);
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		ContratVersement contrat = contrat(compte, demande.numeroContrat());
		Activite.contrat(contrat.numeroContrat());
		Activite.produit(contrat.produit());
		var dejaEnvoyee = demandes.findById(demande.id());
		if (dejaEnvoyee.isPresent()) {
			Activite.sansLigne(); // double envoi : la ligne « arbitrage demandé » est déjà écrite
			return renvoyer(dejaEnvoyee.get(), contrat, demande);
		}
		Controle controle = controler(compte, demande);
		Activite.montant(controle.estime());
		Enregistrement enregistrement;
		try {
			enregistrement = ordres.passer(new DemandeOrdre(demande.id(), contrat.numeroContrat(), TypeOrdre.ARBITRAGE,
					demande.supportDepart(), demande.supportArrivee(), controle.montant(), controle.parts()));
		} catch (MontantInsuffisant insuffisant) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, disponible(insuffisant.getDisponible()));
		} catch (DemandeInvalide invalide) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, invalide.getMessage());
		}
		if (!enregistrement.nouveau()) {
			// Deux envois simultanés : le premier, validé pendant que celui-ci attendait le verrou du contrat, a gagné.
			Activite.sansLigne();
			return renvoyer(demandes.findById(demande.id()).orElseThrow(OrdreDejaUtilise::new), contrat, demande);
		}
		Ordre ordre = enregistrement.ordre();
		demandes.save(new DemandeArbitrage(ordre.getId(), contrat.numeroContrat(), contrat.produit(),
				demande.supportDepart(), demande.supportArrivee(), demande.totalite() ? null : demande.montant(),
				demande.totalite(), controle.estime(), ordre.getDemandeLe()));
		return vue(ordre.getId(), contrat, demande, controle, ordre.getDateExecutionPrevue(),
				STATUTS.get(ordre.getStatut()));
	}

	/** Double envoi : la demande déjà enregistrée si c'est la même, sinon refus (identifiant réutilisé). */
	private Vue renvoyer(DemandeArbitrage fiche, ContratVersement contrat, Demande demande) {
		if (!fiche.memeDemande(contrat.numeroContrat(), demande.supportDepart(), demande.supportArrivee(),
				demande.montant(), demande.totalite())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DEJA_ENVOYEE);
		}
		Ordre ordre = ordres.ordres(List.of(fiche.getOrdreId())).get(fiche.getOrdreId());
		return new Vue(fiche.getOrdreId(), fiche.getNumeroContrat(), fiche.getProduit(), fiche.getSupportDepart(),
				nom(fiche.getSupportDepart()), fiche.getSupportArrivee(), nom(fiche.getSupportArrivee()),
				fiche.getMontantEstime(), !FondsEuros.est(fiche.getSupportDepart()), fiche.isTotalite(), false,
				BigDecimal.ZERO, ordre.getDateExecutionPrevue(),
				delai(fiche.getProduit(), fiche.getSupportDepart(), fiche.getSupportArrivee()),
				STATUTS.get(ordre.getStatut()),
				rythme(fiche.getSupportDepart(), fiche.getSupportArrivee()).isPresent());
	}

	/** AV-08 / PER-12 : arbitrages demandés par la cliente sur ce contrat, du plus récent au plus ancien (lecture). */
	@Transactional(readOnly = true)
	public List<ArbitrageSuivi> duContrat(String numeroContrat) {
		List<DemandeArbitrage> fiches = demandes.findByNumeroContratOrderByDemandeLeDesc(numeroContrat);
		Set<UUID> ids = fiches.stream().map(DemandeArbitrage::getOrdreId).collect(Collectors.toSet());
		Map<UUID, Ordre> ordresParId = ordres.ordres(ids);
		Map<UUID, LocalDate> datesDeValeur = executions.datesDeValeur(ids);
		return fiches.stream().map(f -> suivi(f, ordresParId.get(f.getOrdreId()), datesDeValeur.get(f.getOrdreId())))
				.toList();
	}

	/** Identifiants des ordres d'arbitrage demandés par la cliente (pas un rééquilibrage), pour le suivi. */
	@Transactional(readOnly = true)
	public Set<UUID> idsDuContrat(String numeroContrat) {
		return demandes.findByNumeroContratOrderByDemandeLeDesc(numeroContrat).stream()
				.map(DemandeArbitrage::getOrdreId).collect(Collectors.toSet());
	}

	private ArbitrageSuivi suivi(DemandeArbitrage fiche, Ordre ordre, LocalDate dateValeur) {
		// Montant réel une fois exécuté ; entre deux UC, celui de la vente dès qu'elle est faite (l'achat suit).
		BigDecimal reel = ordre.getStatut() == StatutOrdre.EXECUTE ? ordre.getMontantReel() : ordre.getMontantVente();
		boolean estimation = reel == null && !FondsEuros.est(fiche.getSupportDepart());
		return new ArbitrageSuivi(fiche.getOrdreId(), fiche.getSupportDepart(), nom(fiche.getSupportDepart()),
				fiche.getSupportArrivee(), nom(fiche.getSupportArrivee()), reel != null ? reel : fiche.getMontantEstime(),
				estimation, STATUTS.get(ordre.getStatut()), fiche.getDemandeLe(), ordre.getDateExecutionPrevue(),
				dateValeur, ordre.getStatut() == StatutOrdre.REJETE ? ordre.getMotifRejet() : null,
				ordre.getMontantVente() != null && ordre.getStatut() == StatutOrdre.EN_COURS,
				rythme(fiche.getSupportDepart(), fiche.getSupportArrivee()).isPresent());
	}

	/** Tous les contrôles, dans l'ordre : contrat, gestion libre, départ, arrivée, montant. */
	private Controle controler(Compte compte, Demande demande) {
		exigerOuvert();
		exigerComplete(demande);
		ContratVersement contrat = contrat(compte, demande.numeroContrat());
		if (contrat.mode() != ModeGestion.LIBRE) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, RESERVE_LIBRE);
		}
		String depart = demande.supportDepart();
		BigDecimal encours = positions.encours(contrat.numeroContrat(), depart);
		if (encours.signum() <= 0) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, NON_DETENU);
		}
		controlerArrivee(compte, contrat.produit(), demande.supportArrivee());
		BigDecimal disponible = ordres.montantDisponible(contrat.numeroContrat(), depart);
		if (disponible.signum() == 0) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, disponible(disponible));
		}
		boolean ordreEnCours = disponible.compareTo(encours) < 0;
		// Un montant égal au disponible vaut « Tout arbitrer », même sous le minimum.
		if (demande.totalite() || montantValide(demande.montant()).compareTo(disponible) == 0) {
			// Sans ordre en cours, une UC se vend en parts : aucun reste ; sinon le disponible, en euros.
			if (!FondsEuros.est(depart) && !ordreEnCours) {
				return new Controle(contrat, null, positions.parts(contrat.numeroContrat(), depart), disponible, false);
			}
			return new Controle(contrat, disponible, null, disponible, ordreEnCours);
		}
		BigDecimal montant = montantValide(demande.montant());
		BigDecimal minimum = libre.minimum();
		if (montant.compareTo(minimum) < 0) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, String.format(MINIMUM, euros(minimum)));
		}
		if (montant.compareTo(disponible) > 0) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, disponible(disponible));
		}
		BigDecimal reste = disponible.subtract(montant);
		if (reste.signum() > 0 && reste.compareTo(minimum) < 0) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, String.format(RESTE, euros(minimum)));
		}
		return new Controle(contrat, montant, null, montant, false);
	}

	/**
	 * Fonds en euros : toujours possible. UC : encore au catalogue, profil validé, contrôle PPE (en attente d'un
	 * responsable : refus avec le message de la conformité), puis adéquation au profil (refus tracé).
	 */
	private void controlerArrivee(Compte compte, Produit produit, String arrivee) {
		if (FondsEuros.est(arrivee)) {
			return;
		}
		if (catalogue.support(arrivee).map(SupportUc::retire).orElse(true)) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, ARRIVEE_INDISPONIBLE);
		}
		String profil = profils.profilValide(compte.getCustomerId()).map(ProfilKyc::getProfilInvestisseur)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, PROFIL_A_VALIDER));
		Verdict verdict = conformite.controlerProposition(compte.getCustomerId(), produit);
		if (!verdict.poursuivre()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, verdict.message());
		}
		try {
			adequation.controler(compte.getCustomerId(), produit, profil, arrivee, TypeOrdre.ARBITRAGE.name());
		} catch (SupportInadapte inadapte) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, inadapte.getMessage());
		}
	}

	private Vue vue(UUID id, ContratVersement contrat, Demande demande, Controle controle, LocalDate dateExecution,
			String statut) {
		return new Vue(id, contrat.numeroContrat(), contrat.produit(), demande.supportDepart(),
				nom(demande.supportDepart()), demande.supportArrivee(), nom(demande.supportArrivee()), controle.estime(),
				!FondsEuros.est(demande.supportDepart()), demande.totalite(), controle.ordreEnCours(), BigDecimal.ZERO,
				dateExecution, delai(contrat.produit(), demande.supportDepart(), demande.supportArrivee()), statut,
				rythme(demande.supportDepart(), demande.supportArrivee()).isPresent());
	}

	/** CU-543 : motif lisible d'un refus (jamais de donnée de la cliente) ; null pour une erreur technique. */
	static String motif(RuntimeException refus) {
		if (!(refus instanceof DemandeRefusee demande) || demande.getMessage() == null) {
			return null;
		}
		String message = demande.getMessage();
		if (message.startsWith(DISPONIBLE.substring(0, DISPONIBLE.indexOf('%')))) {
			return "MONTANT_INDISPONIBLE";
		}
		if (message.startsWith(MINIMUM.substring(0, MINIMUM.indexOf('%')))) {
			return "MONTANT_SOUS_MINIMUM";
		}
		if (message.startsWith(RESTE.substring(0, RESTE.indexOf('%')))) {
			return "RESTE_SOUS_MINIMUM";
		}
		if (message.equals(ControleConformite.EN_COURS_DE_VALIDATION)) {
			return "PPE_EN_ATTENTE";
		}
		return MOTIFS.getOrDefault(message, "AUTRE");
	}

	private void exigerOuvert() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

	private static void exigerComplete(Demande demande) {
		if (demande == null || demande.id() == null || demande.supportDepart() == null
				|| demande.supportArrivee() == null || !demande.totalite() && demande.montant() == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DEMANDE_INCOMPLETE);
		}
		if (demande.supportDepart().equals(demande.supportArrivee())) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MEME_SUPPORT);
		}
	}

	private ContratVersement contrat(Compte compte, String numeroContrat) {
		// Titulaire vérifié avant contratDe : son ContratIntrouvable marquerait « à annuler » la transaction du
		// récapitulatif (gardée sur un refus), qui finirait en erreur 500 au lieu du refus 403.
		String numero = numeroContrat == null ? "" : numeroContrat.strip();
		if (gestion.titulaire(numero).filter(compte.getCustomerId()::equals).isEmpty()) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
		}
		return gestion.contratDe(compte.getCustomerId(), numero);
	}

	private static BigDecimal montantValide(BigDecimal montant) {
		if (montant.signum() <= 0 || montant.stripTrailingZeros().scale() > ECHELLE) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MONTANT_INVALIDE);
		}
		return montant.setScale(ECHELLE);
	}

	/** Délai affiché : celui du produit, ou « selon la prochaine valeur liquidative (…) » si une VL n'est pas quotidienne. */
	private String delai(Produit produit, String depart, String arrivee) {
		return rythme(depart, arrivee).map(r -> String.format(DELAI_VL, r)).orElse(DELAIS.get(produit));
	}

	/** Rythme non quotidien le moins fréquent des deux supports (un support retiré garde sa périodicité) ; vide sinon. */
	private Optional<String> rythme(String depart, String arrivee) {
		return Stream.of(depart, arrivee).filter(code -> !FondsEuros.est(code))
				.map(code -> catalogue.support(code).map(SupportUc::periodiciteVl).orElse(""))
				.map(p -> p.strip().toLowerCase(Locale.ROOT)).filter(RYTHMES_NON_QUOTIDIENS::contains)
				.max(Comparator.comparingInt(RYTHMES_NON_QUOTIDIENS::indexOf));
	}

	private String nom(String code) {
		return FondsEuros.est(code) ? NOM_FONDS_EUROS : catalogue.support(code).map(SupportUc::nom).orElse(code);
	}

	private static String disponible(BigDecimal montant) {
		return String.format(DISPONIBLE, euros(montant));
	}

	/** « 2 000 », « 26,96 » : centimes seulement s'il y en a, espace des milliers. */
	static String euros(BigDecimal montant) {
		DecimalFormatSymbols symboles = new DecimalFormatSymbols();
		symboles.setGroupingSeparator(' ');
		symboles.setDecimalSeparator(',');
		boolean rond = montant.stripTrailingZeros().scale() <= 0;
		return new DecimalFormat(rond ? "#,##0" : "#,##0.00", symboles).format(montant);
	}

	/** Identifiant d'ordre déjà utilisé par un autre ordre que cette demande (409). */
	static class OrdreDejaUtilise extends DemandeRefusee {

		private static final long serialVersionUID = 1L;

		OrdreDejaUtilise() {
			super(HttpStatus.CONFLICT, DEJA_ENVOYEE);
		}

	}

}
