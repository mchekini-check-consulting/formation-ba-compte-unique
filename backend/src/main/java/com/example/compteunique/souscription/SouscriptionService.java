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
	static final Map<Produit, String> DEJA_SOUSCRIT = Map.of(Produit.PER, "Vous avez déjà un PER.", Produit.AV,
			"Vous avez déjà une assurance vie.");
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
			Map.entry(CODE_INCORRECT, "CODE_SMS_FAUX"));

	private static final Map<Produit, String> NOMS = Map.of(Produit.PER, "PER", Produit.AV, "assurance vie");
	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);

	public enum Etape {
		VERSEMENT, SIGNATURE, SIGNEE
	}

	/** Souscription dont la cliente demande le code de signature. */
	record DemandeSignature(UUID cliente, Long souscriptionId) {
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
	 */
	public record Etat(Produit produit, Statut profil, Etape etape, BigDecimal minimum, BigDecimal montant,
			String origineFonds, String originePrecision, List<Beneficiaire> beneficiaires, OffsetDateTime codeEnvoyeLe,
			OffsetDateTime bloqueeJusquAu, String numeroContrat, boolean documentsLus, ProfilGestion profilGestionParDefaut,
			String statutControle, String messageControle, List<FraisAffiche> frais, String versionConditions,
			Estimation estimationFiscale, GestionAvantSignature.Vue gestion, TypeClause typeClause, String texteClause,
			ClauseStandard clauseStandard) {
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
		UUID cliente = compte.getCustomerId();
		Statut profil = profils.statut(cliente);
		boolean documentsLus = documentsLus(cliente, produit);
		// Lot 5 : profil de la gestion pilotée par défaut (règle de PER-07 / AV-07, module Gestion).
		Optional<ProfilKyc> kyc = profils.profilValide(cliente);
		ProfilGestion parDefaut = kyc.map(ProfilKyc::getProfilInvestisseur)
				.map(gestion::profilParDefaut).orElse(null);
		Optional<Souscription> souscription = souscriptions.findByCustomerIdAndProduit(cliente, produit);
		if (souscription.isEmpty()) {
			String contratExistant = contratExistant(cliente, produit);
			return new Etat(produit, profil, contratExistant == null ? Etape.VERSEMENT : Etape.SIGNEE, MINIMUM, null,
					null, null, List.of(), null, null, contratExistant, documentsLus, parDefaut, null, null,
					tarifs.fraisASouscrire(produit, typesDeFrais(null)), tarifs.versionASouscrire(produit), null, null,
					TypeClause.AUCUN, null, clauseProposee(produit));
		}
		Souscription s = souscription.get();
		Clause clause = clause(s);
		Optional<Verdict> controle = s.estSignee() ? Optional.empty() : conformite.etatSouscription(s.getId());
		return new Etat(produit, profil, s.estSignee() ? Etape.SIGNEE : Etape.SIGNATURE, MINIMUM, s.getMontant(),
				s.getOrigineFonds(), s.getOriginePrecision(),
				clause.beneficiaires(), s.getCodeEnvoyeLe(), s.getBloqueeJusquAu(), s.getNumeroContrat(), documentsLus, parDefaut,
				controle.map(v -> v.statut().name()).orElse(null), controle.map(Verdict::message).orElse(null),
				tarifs.fraisASouscrire(produit, typesDeFrais(s.getModeGestion())), tarifs.versionASouscrire(produit),
				estimationFiscale(compte, s), gestionChoisie.vue(s, kyc), clause.type(),
				ClauseStandard.texte(clause.versionTexte()), clauseProposee(produit));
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
		Optional<Souscription> existante = souscriptions.findWithLockByCustomerIdAndProduit(cliente, produit);
		if (existante.map(Souscription::estSignee).orElse(false) || contratExistant(cliente, produit) != null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DEJA_SOUSCRIT.get(produit));
		}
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
		Souscription souscription = existante.orElseGet(() -> new Souscription(cliente, produit, maintenant()));
		souscription.versement(montant, origine, precision);
		enregistrer(souscriptions.saveAndFlush(souscription), clause);
		return etat(jetonSession, produit);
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
		if (produit == Produit.PER) {
			return Clause.AUCUNE;
		}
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
				|| clauseProposee(produit) != null;
	}

	/** Clause standard proposée à la souscription ; vide : les trois choix ne sont pas ouverts pour ce produit. */
	private ClauseStandard clauseProposee(Produit produit) {
		boolean ouverte = Boolean.TRUE.equals(fonctionnalites.etats().get(ClausesDeces.INTERRUPTEUR));
		return ouverte && produit == Produit.AV ? ClauseStandard.ACTUELLE : null;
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
		return new DemandeSignature(cliente, souscription.getId());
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
		return new DemandeSignature(cliente, souscription.getId());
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
	 * blocage) est enregistré et la cliente peut demander un nouveau code.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "contrat souscrit", messageEchec = "souscription refusée")
	public Etat signer(String jetonSession, Produit produit, String code, VersionsVues vues) {
		try {
			return signerControle(jetonSession, produit, code, vues);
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
		if (DEJA_SOUSCRIT.containsValue(message)) {
			return "DEJA_SOUSCRIT";
		}
		return MOTIFS.getOrDefault(message, Clause.MOTIFS.getOrDefault(message, AUTRE));
	}

	private Etat signerControle(String jetonSession, Produit produit, String code, VersionsVues vues) {
		Compte compte = comptes.compteCourant(jetonSession);
		UUID cliente = compte.getCustomerId();
		Activite.cliente(cliente);
		Activite.produit(produit);
		Souscription souscription = enCoursAvecVersement(cliente, produit);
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
		return etat(jetonSession, produit);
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
		Souscription souscription = souscriptions.findWithLockByCustomerIdAndProduit(cliente, produit)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, VERSEMENT_REQUIS));
		if (souscription.estSignee()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DEJA_SOUSCRIT.get(produit));
		}
		return souscription;
	}

	/** Contrat déjà ouvert pour ce produit (par exemple un contrat de test du module Gestion), vide sinon. */
	private String contratExistant(UUID cliente, Produit produit) {
		return gestion.numeroContrat(cliente, produit).orElse(null);
	}

	/** PER-02 / AV-02 : les deux documents du produit ouverts et cochés (fonction publique du module Découverte). */
	private boolean documentsLus(UUID cliente, Produit produit) {
		return documents.peutContinuer(cliente, DocumentsProduits.Produit.valueOf(produit.name()));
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
