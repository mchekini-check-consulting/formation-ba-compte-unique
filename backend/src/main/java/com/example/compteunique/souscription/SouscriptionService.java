package com.example.compteunique.souscription;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.clausedeces.Beneficiaire;
import com.example.compteunique.clausedeces.Clause;
import com.example.compteunique.clausedeces.ClauseStandard;
import com.example.compteunique.clausedeces.ClausesDeces;
import com.example.compteunique.clausedeces.TypeClause;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.decouverte.DocumentsProduits;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Estimation;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilClientService.Statut;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.souscription.GestionAvantSignature.DemandeGestion;
import com.example.compteunique.souscription.GestionAvantSignature.Proposition;
import com.example.compteunique.souscription.GestionRefusee.EtapeACorriger;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TauxDuContrat.FraisAffiche;
import com.example.compteunique.tarifs.TypeFrais;

/**
 * CU-312 (PER-04) et CU-330 (AV-01) : souscrire un PER ou une assurance vie par code SMS, avec un premier versement
 * (module Souscription, ADR-001).
 * <ul>
 * <li>Profil investisseur validé de moins de 12 mois obligatoire (CU-10), contrôlé à la saisie et à la signature :
 * sinon la cliente refait le questionnaire et aucun versement n'est enregistré ; la souscription en cours est
 * conservée.</li>
 * <li>Premier versement d'au moins 100 € depuis le compte courant Hi-Tech Bank (seule source : au nom de la cliente,
 * jamais en espèces), avec l'origine des fonds. PER : compartiment 1.</li>
 * <li>Clause bénéficiaire facultative ({@link Clause}, CU-343) : sans bénéficiaire, le capital entre dans la
 * succession. Assurance vie : âge de la titulaire enregistré avec le versement.</li>
 * <li>Signature par code SMS distincte de la convention : code valable 5 minutes, nouveau code possible ; au 3e code
 * erroné, signature bloquée 30 minutes (décision PO du 22/11/2026).</li>
 * <li>CU-528 : mode de gestion et supports choisis avant la signature ({@link GestionAvantSignature}), par défaut la
 * gestion pilotée. Un choix qui ne convient plus (montant, profil, support) bloque l'envoi du code et la signature.</li>
 * <li>Code correct : compte courant débité, contrat créé dans le mode choisi (module Gestion) et versement réparti
 * selon ce choix (ordres, contrôle d'adéquation CU-349), dans une seule transaction.</li>
 * <li>Gel des avoirs et PPE (CU-10) : contrôle refait quand la cliente demande le code ({@link SouscriptionControlee}) ;
 * aucune signature sans contrôle favorable de cette souscription.</li>
 * </ul>
 */
@Service
@Loggable
public class SouscriptionService {

	static final BigDecimal MINIMUM = new BigDecimal("100");
	static final Duration BLOCAGE = Duration.ofMinutes(30);
	static final String AUTRE = "AUTRE";
	static final Set<String> ORIGINES = Set.of("REVENUS", "EPARGNE", "HERITAGE_DONATION", "VENTE_BIEN", AUTRE);
	static final int PRECISION_LONGUEUR_MAX = 200;
	private static final int MONTANT_ECHELLE_MAX = 2;

	// Pas de message dans PER-02 / AV-02 : l'écran renvoie d'abord vers Découvrir ; refus du serveur si l'adresse est forcée.
	// PER-02 / AV-02, libellé du PO (28/11/2026).
	static final String DOCUMENTS_REQUIS = "Vous devez ouvrir et lire les documents d'information avant de souscrire.";
	static final String PROFIL_REQUIS = "Complétez ou revalidez votre profil investisseur avant de souscrire.";
	static final Map<Produit, String> MESSAGE_MINIMUM = Map.of(Produit.PER, "Le premier versement minimum est de 100 €",
			Produit.AV, "Le versement initial minimum est de 100 €");
	static final String MONTANT_INVALIDE = "Saisissez un montant en euros et centimes.";
	static final String ORIGINE_REQUISE = "Indiquez l'origine des fonds.";
	static final String PRECISION_REQUISE = "Précisez l'origine des fonds (200 caractères au plus).";
	static final String SOLDE_INSUFFISANT = "Solde de votre compte courant insuffisant";
	static final String ABANDONNEE = "Cette souscription a été abandonnée. Aucun contrat n'est créé et rien n'est débité.";
	static final String ABANDON_IMPOSSIBLE = "Vous ne pouvez pas abandonner cette souscription : une vérification est en "
			+ "cours ou n'a pas abouti.";
	static final String DEJA_SIGNEE = "Cette souscription est déjà signée : votre contrat est ouvert.";
	static final String VERSEMENT_REQUIS = "Indiquez d'abord votre premier versement.";
	static final String CODE_REQUIS = "Demandez un code pour signer.";
	/** CU-539 (PO 03/12/2026) : conditions changées depuis l'affichage du récapitulatif. */
	static final String ESTIMATION_CHANGEE = "Votre versement a changé depuis le récapitulatif (estimation fiscale) : "
			+ "vérifiez le nouveau récapitulatif avant de signer.";
	static final String FRAIS_MIS_A_JOUR = "Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.";
	/** CU-528 : la cliente ne signe jamais une répartition qu'elle n'a pas vue (catalogue ou grille changés). */
	static final String GESTION_CHANGEE = "La répartition de votre versement a changé depuis le récapitulatif : "
			+ "vérifiez-la, puis demandez un nouveau code.";
	static final String CODE_EXPIRE = "Code expiré : demandez un nouveau code.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUEE = "Trois codes erronés : la signature est bloquée jusqu'à %s.";
	/** CU-343 / CU-620 (PO 23/12/2026) : interrupteur désactivé après le choix ; sa clause n'est jamais retirée sans elle. */
	static final String CLAUSE_INDISPONIBLE = "Votre choix de bénéficiaires en cas de décès n'est plus disponible pour le "
			+ "moment : refaites votre choix à l'étape du versement avant de signer.";

	/** CU-543 (PO 09/12/2026) : code lisible de chaque refus, pour le champ motif de la ligne « souscription refusée ». */
	private static final Map<String, String> MOTIFS = Map.ofEntries(Map.entry(DOCUMENTS_REQUIS, "DOCUMENTS_NON_LUS"),
			Map.entry(PROFIL_REQUIS, "PROFIL_NON_VALIDE"), Map.entry(MONTANT_INVALIDE, "MONTANT_INVALIDE"),
			Map.entry(ORIGINE_REQUISE, "ORIGINE_FONDS_MANQUANTE"), Map.entry(PRECISION_REQUISE, "ORIGINE_FONDS_MANQUANTE"),
			Map.entry(SOLDE_INSUFFISANT, "SOLDE_INSUFFISANT"), Map.entry(VERSEMENT_REQUIS, "VERSEMENT_MANQUANT"),
			Map.entry(CODE_REQUIS, "CODE_NON_DEMANDE"), Map.entry(ESTIMATION_CHANGEE, "ESTIMATION_CHANGEE"),
			Map.entry(FRAIS_MIS_A_JOUR, "FRAIS_MIS_A_JOUR"),
			Map.entry(GESTION_CHANGEE, "REPARTITION_CHANGEE"), Map.entry(CODE_EXPIRE, "CODE_EXPIRE"),
			Map.entry(CODE_INCORRECT, "CODE_SMS_FAUX"), Map.entry(ABANDONNEE, "SOUSCRIPTION_ABANDONNEE"),
			Map.entry(ABANDON_IMPOSSIBLE, "CONTROLE_NON_ABOUTI"), Map.entry(DEJA_SIGNEE, "DEJA_SIGNEE"));

	private static final Map<Produit, String> NOMS = Map.of(Produit.PER, "PER", Produit.AV, "assurance vie");
	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);

	public enum Etape {
		VERSEMENT, SIGNATURE, SIGNEE
	}

	/** Souscription à contrôler ; porteeDesSupports : {@link GestionAvantSignature#porteeDesSupports}. */
	record DemandeSignature(UUID cliente, Long souscriptionId, Long porteeDesSupports) {
	}

	/** Versions affichées au récapitulatif : conditions tarifaires (CU-539), gestion et répartition (CU-528). */
	public record VersionsVues(String conditions, String gestion) {
	}

	/** Demande de l'étape du premier versement ; typeClause vide : déduit des bénéficiaires (vides : succession). */
	public record DemandeVersement(BigDecimal montant, String origineFonds, String originePrecision,
			TypeClause typeClause, List<Beneficiaire> beneficiaires) {
	}

	/**
	 * État du parcours, pour reprendre au même endroit ; CU-539 : frais du contrat montrés avant la signature. CU-343 :
	 * texteClause : clause standard choisie ; clauseStandard : proposée, vide si les trois choix ne sont pas ouverts.
	 * CU-705 : souscriptionId et commenceeLe : souscription en cours ; contrats : ceux de ce produit déjà ouverts. L'étape
	 * SIGNEE n'est renvoyée que par la signature, pour le contrat qu'elle vient de créer.
	 */
	public record Etat(Produit produit, Statut profil, Etape etape, BigDecimal minimum, BigDecimal montant,
			String origineFonds, String originePrecision, List<Beneficiaire> beneficiaires, OffsetDateTime codeEnvoyeLe,
			OffsetDateTime bloqueeJusquAu, String numeroContrat, boolean documentsLus, ProfilGestion profilGestionParDefaut,
			String statutControle, String messageControle, List<FraisAffiche> frais, String versionConditions,
			Estimation estimationFiscale, GestionAvantSignature.Vue gestion, TypeClause typeClause, String texteClause,
			ClauseStandard clauseStandard, Long souscriptionId, OffsetDateTime commenceeLe, List<LigneContrat> contrats) {
	}

	private final CompteService comptes;
	private final CompteRepository comptesVerrouilles;
	private final MouvementRepository mouvements;
	private final DossierRepository dossiers;
	private final ProfilClientService profils;
	private final ModeDeGestion gestion;
	private final GestionAvantSignature gestionChoisie;
	private final CodesSms codes;
	private final DateMetier dateMetier;
	private final SouscriptionRepository souscriptions;
	private final BeneficiaireClauseRepository clauses;
	private final DocumentsProduits documents;
	private final ControleConformite conformite;
	private final TauxDuContrat tarifs;
	private final Fiscalite fiscalite;
	private final Fonctionnalites fonctionnalites;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public SouscriptionService(CompteService comptes, CompteRepository comptesVerrouilles,
			MouvementRepository mouvements, DossierRepository dossiers, ProfilClientService profils,
			ModeDeGestion gestion, GestionAvantSignature gestionChoisie, CodesSms codes, DateMetier dateMetier, SouscriptionRepository souscriptions,
			BeneficiaireClauseRepository clauses, DocumentsProduits documents,
			ControleConformite conformite, TauxDuContrat tarifs, Fiscalite fiscalite,
			Fonctionnalites fonctionnalites) {
		this.comptes = comptes;
		this.comptesVerrouilles = comptesVerrouilles;
		this.mouvements = mouvements;
		this.dossiers = dossiers;
		this.profils = profils;
		this.gestion = gestion;
		this.gestionChoisie = gestionChoisie;
		this.codes = codes;
		this.dateMetier = dateMetier;
		this.souscriptions = souscriptions;
		this.clauses = clauses;
		this.documents = documents;
		this.conformite = conformite;
		this.tarifs = tarifs;
		this.fiscalite = fiscalite;
		this.fonctionnalites = fonctionnalites;
	}

	@Transactional // la lecture du profil peut enregistrer « à revalider » (CU-415)
	public Etat etat(String jetonSession, Produit produit) {
		Compte compte = comptes.compteCourant(jetonSession);
		return etat(compte, produit, enCours(compte.getCustomerId(), produit));
	}

	private Optional<Souscription> enCours(UUID cliente, Produit produit) {
		return souscriptions.findByCustomerIdAndProduitAndStatut(cliente, produit, Souscription.EN_COURS);
	}

	private Etat etat(Compte compte, Produit produit, Optional<Souscription> souscription) {
		UUID cliente = compte.getCustomerId();
		List<LigneContrat> contrats = gestion.contratsDe(cliente).stream().filter(c -> c.produit() == produit).toList();
		Statut profil = profils.statut(cliente);
		boolean documentsLus = documentsLus(cliente, produit);
		// Lot 5 : profil de la gestion pilotée par défaut (règle de PER-07 / AV-07, module Gestion).
		Optional<ProfilKyc> kyc = profils.profilValide(cliente);
		ProfilGestion parDefaut = kyc.map(ProfilKyc::getProfilInvestisseur)
				.map(gestion::profilParDefaut).orElse(null);
		if (souscription.isEmpty()) {
			return new Etat(produit, profil, Etape.VERSEMENT, MINIMUM, null,
					null, null, List.of(), null, null, null, documentsLus, parDefaut, null, null,
					tarifs.fraisASouscrire(produit, typesDeFrais(null)), tarifs.versionASouscrire(produit), null, null,
					TypeClause.AUCUN, null, clauseProposee(), null, null, contrats);
		}
		Souscription s = souscription.get();
		Clause clause = clause(s);
		// Signée : ses lectures viennent de lui être rattachées, elles ne comptent plus pour la souscription suivante.
		boolean lus = s.estSignee() || documentsLus;
		Optional<Verdict> controle = s.estSignee() ? Optional.empty() : conformite.etatSouscription(s.getId());
		return new Etat(produit, profil, s.estSignee() ? Etape.SIGNEE : Etape.SIGNATURE, MINIMUM, s.getMontant(),
				s.getOrigineFonds(), s.getOriginePrecision(),
				clause.beneficiaires(), s.getCodeEnvoyeLe(), s.getBloqueeJusquAu(), s.getNumeroContrat(), lus, parDefaut,
				controle.map(v -> v.statut().name()).orElse(null), controle.map(Verdict::message).orElse(null),
				tarifs.fraisASouscrire(produit, typesDeFrais(s.getModeGestion())), tarifs.versionASouscrire(produit),
				estimationFiscale(compte, s), gestionChoisie.vue(s, kyc), clause.type(),
				ClauseStandard.texte(clause.versionTexte()), clauseProposee(), s.getId(), s.getCreeLe(), contrats);
	}

	/** CU-528 : frais du mode choisi ; mandat : taux tout compris ; surcoût seulement en gestion pilotée (défaut). */
	static List<TypeFrais> typesDeFrais(ModeGestion mode) {
		return switch (mode) {
			case MANDAT -> List.of(TypeFrais.MANDAT);
			case LIBRE -> List.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.FONDS_EUROS);
			case null, default -> List.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.FONDS_EUROS, TypeFrais.GESTION_PILOTEE);
		};
	}

	/**
	 * PER-08 (CU-315) : part déductible du versement initial PER ; au récapitulatif, estimée pour un encaissement à la
	 * signature (aujourd'hui), puis celle enregistrée à la signature. Assurance vie : aucune.
	 */
	private Estimation estimationFiscale(Compte compte, Souscription s) {
		if (s.getProduit() != Produit.PER || s.getMontant() == null) {
			return null;
		}
		if (s.estSignee()) {
			return fiscalite.lire(Origine.SOUSCRIPTION, s.getId().toString()).orElse(null);
		}
		return fiscalite.estimer(compte.getCustomerId(), naissance(compte), Origine.SOUSCRIPTION, s.getId().toString(),
				null, s.getMontant(), encaissement(maintenant()));
	}

	private static LocalDate encaissement(OffsetDateTime maintenant) {
		return maintenant.atZoneSameInstant(DateMetier.PARIS).toLocalDate();
	}

	/**
	 * Étape du premier versement : montant (100 € au moins, solde suffisant), origine des fonds et, pour l'assurance
	 * vie, la clause bénéficiaire. Une nouvelle saisie remplace la précédente et annule le code déjà envoyé ; la même
	 * saisie renvoyée ne change rien (CU-528 : code et accord d'un responsable conservés).
	 */
	@Transactional
	@LogMetier(message = "versement initial choisi", messageEchec = "souscription refusée")
	public Etat choisirVersement(String jetonSession, Produit produit, DemandeVersement demande) {
		// CU-543 (PO 09/12/2026) : un choix accepté n'a pas de ligne (l'action est la signature) ; un refus (montant
		// sous le minimum, solde, profil, documents...) a sa ligne warn avec son motif.
		Activite.sansLigne();
		Activite.produit(produit);
		try {
			return choisirVersementControle(jetonSession, produit, demande);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Etat choisirVersementControle(String jetonSession, Produit produit, DemandeVersement demande) {
		Compte compte = comptes.compteCourant(jetonSession);
		UUID cliente = compte.getCustomerId();
		Activite.cliente(cliente);
		exigerDocumentsLus(cliente, produit);
		exigerProfilValide(cliente);
		BigDecimal montant = montantValide(demande.montant(), produit).setScale(MONTANT_ECHELLE_MAX);
		String origine = demande.origineFonds();
		String precision = precisionValide(origine, demande.originePrecision());
		Clause clause = clauseDemandee(compte, produit, demande);
		if (centimes(montant) > compte.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT);
		}
		souscriptions.verrouillerCliente(cliente.toString());
		Optional<Souscription> existante = enCoursVerrouillee(cliente, produit);
		if (existante.isPresent()) {
			Souscription s = existante.get();
			boolean inchangee = s.memeVersement(montant, origine, precision) && clause(s).memeQue(clause);
			if (!annulerSiModifiee(s, inchangee)) {
				if (!clause(s).equals(clause)) {
					enregistrer(s, clause); // orthographe ou ordre seulement : le code reste valable
				}
				return etat(jetonSession, produit);
			}
		}
		// CU-521 : le montant et l'origine sont renseignés avant le premier enregistrement (colonnes obligatoires).
		Souscription souscription = existante.orElseGet(() -> nouvelle(cliente, produit));
		souscription.versement(montant, origine, precision);
		enregistrer(souscriptions.saveAndFlush(souscription), clause);
		if (existante.isEmpty()) {
			documents.rattacher(cliente, documentsDe(produit), souscription.getId());
		}
		return etat(jetonSession, produit);
	}

	/** CU-705 : après un abandon, les codes erronés et le blocage de 30 minutes continuent. */
	private Souscription nouvelle(UUID cliente, Produit produit) {
		Souscription souscription = new Souscription(cliente, produit, maintenant());
		souscriptions.findFirstByCustomerIdAndProduitOrderByIdDesc(cliente, produit).filter(Souscription::estAbandonnee)
				.ifPresent(souscription::reprendreBlocage);
		return souscription;
	}

	/**
	 * CU-705 : abandon d'une souscription non signée ; rien n'est débité. Refusé tant qu'un contrôle de conformité
	 * (souscription ou supports) est en attente, bloqué ou refusé. Gardés : dates, montant, origine des fonds, gestion,
	 * codes erronés, blocage, contrôles et lectures ; effacés : bénéficiaires, précision libre et code SMS.
	 */
	@Transactional
	@LogMetier(message = "souscription abandonnée", messageEchec = "abandon de souscription refusé")
	public Etat abandonner(String jetonSession, Produit produit, Long souscriptionId) {
		Activite.produit(produit);
		try {
			Compte compte = comptes.compteCourant(jetonSession);
			UUID cliente = compte.getCustomerId();
			Activite.cliente(cliente);
			Souscription souscription = deLaCliente(cliente, produit, souscriptionId);
			if (souscription.estSignee()) {
				throw new DemandeRefusee(HttpStatus.CONFLICT, DEJA_SIGNEE);
			}
			if (souscription.estAbandonnee()) {
				Activite.sansLigne();
				return etat(jetonSession, produit);
			}
			if (Stream.of(conformite.etatSouscription(souscriptionId),
					conformite.etatProposition(cliente, produit, gestionChoisie.porteeDesSupports(souscription)))
					.anyMatch(controle -> controle.map(Verdict::message).isPresent())) {
				throw new DemandeRefusee(HttpStatus.CONFLICT, ABANDON_IMPOSSIBLE);
			}
			souscription.abandonner(maintenant());
			clauses.supprimer(souscriptionId);
			documents.servir(cliente, documentsDe(produit), souscriptionId);
			return etat(jetonSession, produit);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private void enregistrer(Souscription souscription, Clause clause) {
		Long id = souscription.getId();
		souscription.clauseStandard(clause.versionTexte());
		clauses.supprimer(id);
		for (int rang = 0; rang < clause.beneficiaires().size(); rang++) {
			clauses.save(new BeneficiaireClause(id, rang + 1, clause.beneficiaires().get(rang)));
		}
	}

	/** Clause contrôlée ; sans l'interrupteur, seules des personnes nommées, pour l'assurance vie (comme avant CU-343). */
	private Clause clauseDemandee(Compte compte, Produit produit, DemandeVersement demande) {
		boolean sansNom = demande.beneficiaires() == null || demande.beneficiaires().isEmpty();
		TypeClause deduit = sansNom ? TypeClause.AUCUN : TypeClause.NOMMEE;
		TypeClause type = demande.typeClause() == null ? deduit : demande.typeClause();
		if (!clausePermise(produit, type)) {
			throw clauseIndisponible();
		}
		Dossier titulaire = dossiers.findById(compte.getDossierId()).orElseThrow(CompteInaccessibleException::new);
		return Clause.valider(type, demande.beneficiaires(), titulaire, dateMetier.maintenant().toLocalDate());
	}

	private boolean clausePermise(Produit produit, TypeClause type) {
		return type == TypeClause.AUCUN || type == TypeClause.NOMMEE && produit == Produit.AV
				|| clauseProposee() != null;
	}

	/** Clause standard proposée à la souscription ; vide : les trois choix ne sont pas ouverts. */
	private ClauseStandard clauseProposee() {
		boolean ouverte = Boolean.TRUE.equals(fonctionnalites.etats().get(ClausesDeces.INTERRUPTEUR));
		return ouverte ? ClauseStandard.ACTUELLE : null;
	}

	private static GestionRefusee clauseIndisponible() {
		return new GestionRefusee(HttpStatus.CONFLICT, CLAUSE_INDISPONIBLE, EtapeACorriger.VERSEMENT,
				"CLAUSE_INDISPONIBLE");
	}

	private void exigerClausePermise(Souscription souscription) {
		if (!clausePermise(souscription.getProduit(), clause(souscription).type())) {
			souscription.codeExpire();
			throw clauseIndisponible();
		}
	}

	/**
	 * CU-10, CU-528 : demande en attente ou bloquée : aucune modification. Modification de la cliente : le code envoyé et
	 * l'accord d'un responsable ne valent plus. Faux si rien ne change : code et accord conservés.
	 */
	private boolean annulerSiModifiee(Souscription souscription, boolean inchangee) {
		boolean arretee = conformite.etatSouscription(souscription.getId()).map(Verdict::message).isPresent();
		if (inchangee && !arretee) {
			return false;
		}
		conformite.nouvelleSaisie(souscription.getId());
		souscription.codeExpire();
		return true;
	}

	/** CU-528 : souscription en cours, modifiable, avant le contrôle des supports choisis (hors transaction). */
	@Transactional
	public DemandeSignature verifierAvantGestion(String jetonSession, Produit produit) {
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		Souscription souscription = enCoursAvecVersement(cliente, produit);
		conformite.refuserPendantAttente(souscription.getId());
		return new DemandeSignature(cliente, souscription.getId(), gestionChoisie.porteeDesSupports(souscription));
	}

	/**
	 * CU-528 : mode de gestion et, en gestion libre, répartition du premier versement, contrôlés pour le montant saisi.
	 * Confirmer la gestion pilotée par défaut enregistre le choix sans annuler le code ni l'accord d'un responsable.
	 */
	@Transactional
	public Etat choisirGestion(String jetonSession, Produit produit, DemandeGestion demande) {
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		exigerDocumentsLus(cliente, produit);
		ProfilKyc profil = exigerProfilValide(cliente);
		Souscription souscription = enCoursAvecVersement(cliente, produit);
		DemandeGestion choix = gestionChoisie.controler(souscription, demande, profil);
		boolean inchangee = gestionChoisie.inchange(souscription, choix, profil);
		if (annulerSiModifiee(souscription, inchangee) || souscription.getModeGestion() == null) {
			gestionChoisie.enregistrer(souscription, choix);
		}
		return etat(jetonSession, produit);
	}

	/**
	 * CU-10 : vérifie, avant le contrôle gel des avoirs et PPE, que la souscription peut être signée. CU-528 : jamais de
	 * code pour un choix de gestion qui ne convient plus au montant ou au profil.
	 */
	@Transactional
	public DemandeSignature verifierAvantCode(String jetonSession, Produit produit) {
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		Souscription souscription = enCoursAvecVersement(cliente, produit);
		refuserSiBloquee(souscription, maintenant());
		exigerClausePermise(souscription);
		gestionChoisie.proposer(souscription, exigerProfilValide(cliente));
		return new DemandeSignature(cliente, souscription.getId(), gestionChoisie.porteeDesSupports(souscription));
	}

	/** CU-705 : contrôle à utiliser pour la liste des supports du tunnel ; vide : celui du produit. */
	@Transactional(readOnly = true)
	public Long porteeDesSupports(String jetonSession, Produit produit) {
		return enCours(comptes.compteCourant(jetonSession).getCustomerId(), produit)
				.map(gestionChoisie::porteeDesSupports).orElse(null);
	}

	/** Envoie un code de signature par SMS (nouveau code après expiration ou erreur), sauf pendant un blocage. */
	@Transactional
	public Etat envoyerCode(String jetonSession, Produit produit) {
		Compte compte = comptes.compteCourant(jetonSession);
		Souscription souscription = enCoursAvecVersement(compte.getCustomerId(), produit);
		OffsetDateTime maintenant = maintenant();
		refuserSiBloquee(souscription, maintenant);
		String contrat = produit == Produit.PER ? "votre PER" : "votre contrat d'assurance vie";
		souscription.codeEnvoye(codes.envoyer(compte, code -> "Hi-Tech Bank : votre code pour signer " + contrat
				+ " est " + code + ". Il est valable 5 minutes."), maintenant);
		return etat(jetonSession, produit);
	}

	/**
	 * Signature : code correct dans les 5 minutes → débit, contrat et versement ; sinon le refus (code erroné, expiré,
	 * blocage) est enregistré et la cliente peut demander un nouveau code. CU-705 : un second envoi de la même signature
	 * (double clic) attend le premier, puis reçoit la même confirmation : un seul contrat, un seul débit.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "contrat souscrit", messageEchec = "souscription refusée")
	public Etat signer(String jetonSession, Produit produit, Long souscriptionId, String code, VersionsVues vues) {
		try {
			return signerControle(jetonSession, produit, souscriptionId, code, vues);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	/**
	 * CU-543 (PO 09/12/2026) : motif lisible d'un refus de souscription, pour la ligne « souscription refusée » (jamais
	 * de donnée de la cliente). null : pas un refus métier (erreur technique : seul son type, err, est écrit).
	 */
	static String motif(RuntimeException refus) {
		if (!(refus instanceof DemandeRefusee demande)) {
			return null;
		}
		if (refus instanceof GestionRefusee gestion) {
			return gestion.getMotif();
		}
		String message = demande.getMessage();
		if (message != null && message.startsWith(BLOQUEE.substring(0, BLOQUEE.indexOf('%')))) {
			return "SIGNATURE_BLOQUEE";
		}
		if (MESSAGE_MINIMUM.containsValue(message)) {
			return "MONTANT_SOUS_MINIMUM";
		}
		return MOTIFS.getOrDefault(message, Clause.MOTIFS.getOrDefault(message, AUTRE));
	}

	private Etat signerControle(String jetonSession, Produit produit, Long souscriptionId, String code,
			VersionsVues vues) {
		Compte compte = comptes.compteCourant(jetonSession);
		UUID cliente = compte.getCustomerId();
		Activite.cliente(cliente);
		Activite.produit(produit);
		Souscription souscription = deLaCliente(cliente, produit, souscriptionId);
		if (souscription.estSignee()) {
			Activite.sansLigne();
			return etat(compte, produit, Optional.of(souscription));
		}
		if (souscription.estAbandonnee()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, ABANDONNEE);
		}
		OffsetDateTime maintenant = maintenant();
		refuserSiBloquee(souscription, maintenant);
		exigerClausePermise(souscription);
		if (souscription.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		// CU-539 (PO 03/12/2026) : la cliente ne signe jamais un taux qu'elle n'a pas vu. Conditions changées depuis
		// l'affichage du récapitulatif : refus avant tout contrôle du code (code toujours valable), ni contrat ni débit.
		if (!tarifs.versionASouscrire(produit).equals(vues.conditions())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, FRAIS_MIS_A_JOUR);
		}
		// PER-08 (CU-315, décision F), même principe : estimation fiscale changée depuis le récapitulatif (plafond, TMI,
		// autre versement signé) : refus avant le code, nouveau récapitulatif, ni contrat ni débit.
		if (produit == Produit.PER && !fiscalite.confirmer(cliente, naissance(compte), Origine.SOUSCRIPTION,
				souscription.getId().toString(), null, souscription.getMontant(), encaissement(maintenant))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, ESTIMATION_CHANGEE);
		}
		ProfilKyc profil = exigerProfilValide(cliente);
		Proposition proposition = propositionVue(souscription, profil, vues.gestion());
		switch (CodesSms.controler(souscription.getCodeHache(), souscription.getCodeEnvoyeLe(),
				souscription.getCodesFaux(), code, maintenant)) {
			case EXPIRE -> {
				souscription.codeExpire();
				throw new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE);
			}
			case INCORRECT -> {
				souscription.codeFaux();
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				souscription.bloquer(maintenant, BLOCAGE);
				throw bloquee(souscription);
			}
			case CORRECT -> {
				// suite ci-dessous
			}
		}
		// Tous les contrôles avant la première écriture : un refus ici ne laisse ni débit ni contrat.
		exigerDocumentsLus(cliente, produit);
		if (!conformite.utiliser(souscription.getId())) {
			souscription.codeExpire();
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		Compte aDebiter = comptesVerrouilles.verrouiller(compte.getId()).orElseThrow(CompteInaccessibleException::new);
		long centimes = centimes(souscription.getMontant());
		if (!aDebiter.isActif() || centimes > aDebiter.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT);
		}
		if (produit == Produit.AV) {
			souscription.ageTitulaire(age(compte, maintenant.toLocalDate()));
		}
		String numero = produit.name() + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
		Activite.contrat(numero);
		Activite.montant(souscription.getMontant());
		String nom = NOMS.get(produit);
		aDebiter.debiter(centimes, maintenant);
		mouvements.save(Mouvement.versementEpargne(aDebiter.getId(), centimes,
				(produit == Produit.PER ? "Premier versement " : "Versement initial ") + nom,
				(produit == Produit.PER ? "PER" : "Assurance vie") + " Hi-Tech Bank " + numero, maintenant));
		gestionChoisie.creerContrat(numero, souscription, profil, proposition);
		if (produit == Produit.PER) {
			fiscalite.signer(Origine.SOUSCRIPTION, souscription.getId().toString(), numero);
		}
		souscription.signer(numero, maintenant);
		documents.servir(cliente, documentsDe(produit), souscription.getId());
		return etat(compte, produit, Optional.of(souscription));
	}

	/**
	 * CU-528 : gestion et répartition contrôlées de nouveau à la signature. Refus si le choix ne convient plus, ou si la
	 * répartition n'est plus celle du récapitulatif ; dans les deux cas, un nouveau code est nécessaire.
	 */
	private Proposition propositionVue(Souscription souscription, ProfilKyc profil, String versionVue) {
		Proposition proposition;
		try {
			proposition = gestionChoisie.proposer(souscription, profil);
		} catch (GestionRefusee refus) {
			souscription.codeExpire();
			throw refus;
		}
		if (!proposition.version().equals(versionVue)) {
			souscription.codeExpire();
			throw new DemandeRefusee(HttpStatus.CONFLICT, GESTION_CHANGEE);
		}
		return proposition;
	}

	private Clause clause(Souscription souscription) {
		return souscription.clause(clauses.findBySouscriptionIdOrderByRang(souscription.getId()));
	}

	private static BigDecimal montantValide(BigDecimal montant, Produit produit) {
		if (montant == null || montant.signum() <= 0 || montant.stripTrailingZeros().scale() > MONTANT_ECHELLE_MAX) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MONTANT_INVALIDE);
		}
		if (montant.compareTo(MINIMUM) < 0) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MESSAGE_MINIMUM.get(produit));
		}
		return montant;
	}

	/** Origine des fonds connue ; sa précision n'est exigée et conservée que pour « autre ». */
	private static String precisionValide(String origine, String saisie) {
		if (origine == null || !ORIGINES.contains(origine)) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, ORIGINE_REQUISE);
		}
		if (!AUTRE.equals(origine)) {
			return null;
		}
		String precision = saisie == null ? "" : saisie.strip();
		if (precision.isEmpty() || precision.length() > PRECISION_LONGUEUR_MAX) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, PRECISION_REQUISE);
		}
		return precision;
	}

	/** Âge de la titulaire (date de naissance du dossier d'ouverture) à la date de signature. */
	private int age(Compte compte, LocalDate le) {
		return Period.between(naissance(compte), le).getYears();
	}

	private LocalDate naissance(Compte compte) {
		return dossiers.findById(compte.getDossierId()).map(Dossier::getDateNaissance)
				.orElseThrow(CompteInaccessibleException::new);
	}

	private Souscription enCoursAvecVersement(UUID cliente, Produit produit) {
		return enCoursVerrouillee(cliente, produit)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, VERSEMENT_REQUIS));
	}

	private Optional<Souscription> enCoursVerrouillee(UUID cliente, Produit produit) {
		return souscriptions.findWithLockByCustomerIdAndProduitAndStatut(cliente, produit, Souscription.EN_COURS);
	}

	/** Souscription désignée par l'écran, verrouillée ; inconnue ou d'une autre cliente : même refus. */
	private Souscription deLaCliente(UUID cliente, Produit produit, Long id) {
		return Optional.ofNullable(id).flatMap(souscriptions::findWithLockById)
				.filter(s -> s.getCustomerId().equals(cliente) && s.getProduit() == produit)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, VERSEMENT_REQUIS));
	}

	private static DocumentsProduits.Produit documentsDe(Produit produit) {
		return DocumentsProduits.Produit.valueOf(produit.name());
	}

	/** PER-02 / AV-02 : les deux documents du produit ouverts et cochés (fonction publique du module Découverte). */
	private boolean documentsLus(UUID cliente, Produit produit) {
		return documents.peutContinuer(cliente, documentsDe(produit));
	}

	private void exigerDocumentsLus(UUID cliente, Produit produit) {
		if (!documentsLus(cliente, produit)) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DOCUMENTS_REQUIS);
		}
	}

	private ProfilKyc exigerProfilValide(UUID cliente) {
		return profils.profilValide(cliente)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, PROFIL_REQUIS));
	}

	private static void refuserSiBloquee(Souscription souscription, OffsetDateTime maintenant) {
		if (souscription.estBloquee(maintenant)) {
			throw bloquee(souscription);
		}
	}

	private static DemandeRefusee bloquee(Souscription souscription) {
		return new DemandeRefusee(HttpStatus.LOCKED, String.format(BLOQUEE,
				DateMetier.heureDeParis(souscription.getBloqueeJusquAu()).format(HEURE)));
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private static long centimes(BigDecimal montant) {
		return montant.movePointRight(MONTANT_ECHELLE_MAX).longValueExact();
	}

}
