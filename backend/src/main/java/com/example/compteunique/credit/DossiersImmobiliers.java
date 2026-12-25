package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.AssuranceEmprunteur.TypeAssurance;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.Departements.Departement;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Cout;
import com.example.compteunique.credit.DossierImmobilier.Etape;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.DossierImmobilier.OrigineApport;
import com.example.compteunique.credit.FinancementDossier.Calcul;
import com.example.compteunique.credit.PlanFinancement.Contenu;
import com.example.compteunique.credit.SimulateurImmobilier.Controle;
import com.example.compteunique.credit.SimulateurImmobilier.Demande;
import com.example.compteunique.credit.SimulateurImmobilier.OrigineFrais;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCharges;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargnes;
import com.example.compteunique.credit.SituationsDeclarees.SaisieRevenus;
import com.example.compteunique.credit.SituationsDeclarees.VueSituation;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-600 et CU-602 : la cliente décrit son projet dans un dossier enregistré à chaque étape. Coût, apport et durée suivent les
 * règles du simulateur ({@link SimulateurImmobilier#controler}). Un dossier n'est lu que par sa cliente ; compte
 * clôturé : lecture et suppression seulement. Une version dépassée (autre onglet) est refusée, jamais écrasée.
 */
@Service
@Loggable
public class DossiersImmobiliers {

	static final String INTERRUPTEUR = "demande-credit-immo";
	static final String INDISPONIBLE = "Le dossier de prêt immobilier sera bientôt disponible.";
	static final String COMPTE_REQUIS = "Un compte courant ouvert est nécessaire pour préparer un dossier de prêt immobilier.";
	static final String INTROUVABLE = "Dossier introuvable";
	static final String AUTRE_PROJET = "Vous avez déjà un dossier en cours. Confirmez qu'il s'agit d'un projet différent.";
	static final String SANS_SIMULATION = "Aucune simulation enregistrée : commencez un dossier vide.";
	static final String VERSION_DEPASSEE = "Votre dossier a été modifié ailleurs, par exemple dans un autre onglet. Votre "
			+ "saisie n'a pas été enregistrée : affichez la dernière version avant de continuer.";
	static final String COMMUNE = "Indiquez la commune ou l'adresse du bien";
	static final String COMMUNE_LONGUE = "Indiquez 200 caractères au plus";
	static final String SURFACE = "Indiquez une surface en m², de 1 à 10 000";
	static final String LOYER = "Indiquez le loyer mensuel prévu, supérieur à 0 €";
	static final String DATE_LIMITE = "Indiquez la date limite pour obtenir votre prêt";
	static final String DATE_PASSEE = "Cette date est passée : indiquez une date à partir d'aujourd'hui";
	static final String ORIGINES = "Choisissez au moins une origine pour votre apport";
	static final String COUT_D_ABORD = "Complétez d'abord le coût de votre projet";
	static final String DELAI_COURT = "Votre date limite est dans moins de 30 jours. Prévenez votre notaire : il peut demander "
			+ "un délai supplémentaire au vendeur.";
	static final String DELAI_PASSE = "Votre date limite est passée. Contactez votre notaire, puis mettez cette date à jour.";
	static final int DELAI_COURT_JOURS = 30;
	static final String BAREME_ABSENT = "Les taux du jour ne sont pas disponibles. Vos réponses sont enregistrées : revenez plus tard.";
	static final String PROJET_INCOMPLET = "Complétez d'abord votre projet, son coût et votre apport.";
	static final String CONFIRMATION = "Cochez cette case pour confirmer vos informations";
	static final String CONFIRMATION_IMPOSSIBLE = "Complétez toutes les étapes avant de confirmer vos informations.";
	static final String SOLDE_INSUFFISANT = "Le solde d'un de vos comptes a baissé : revoyez le montant utilisé à l'étape "
			+ "« Épargne et foyer » avant de confirmer.";

	static final String DUREE_LIMITEE = "La durée de remboursement est limitée à 25 ans. Un début décalé se choisit à l'étape Mon "
			+ "plan de financement.";

	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final int COMMUNE_MAX = 200;
	private static final BigDecimal SURFACE_MAX = new BigDecimal("10000");
	private static final Set<String> CHAMPS_COUT = Set.of("typeBien", "usage", "departement", "prix", "travaux",
			"fraisAgence", "fraisNotaire");
	private static final String CHAMP_DUREE = "dureeAns";
	private static final Set<String> CHAMPS_FINANCEMENT = Set.of("apport", CHAMP_DUREE, "montant");

	private final CompteService comptes;
	private final DossierImmobilierRepository dossiers;
	private final SimulationImmobiliereRepository simulations;
	private final SimulateurImmobilier simulateur;
	private final SituationsDeclarees situations;
	private final FinancementDossier financement;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	public DossiersImmobiliers(CompteService comptes, DossierImmobilierRepository dossiers,
			SimulationImmobiliereRepository simulations, SimulateurImmobilier simulateur,
			SituationsDeclarees situations, FinancementDossier financement, DateMetier dateMetier, Fonctionnalites fonctionnalites) {
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.simulations = simulations;
		this.simulateur = simulateur;
		this.situations = situations;
		this.financement = financement;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	/** Une ligne de la liste : de quoi reconnaître son projet. */
	public record Resume(Long id, NatureBien natureBien, String commune, BigDecimal prix, OffsetDateTime modifieLe,
			LocalDate effaceLe, LocalDate dateLimite) {
	}

	/** compteRequis : message si le compte courant n'est pas ouvert ; simuleeLe : dernière simulation, vide sans aucune. */
	public record Accueil(List<Resume> dossiers, OffsetDateTime simuleeLe, String compteRequis,
			List<Departement> departements) {
	}

	/** Réponses vides : non. */
	public record Depart(Boolean depuisSimulation, Boolean autreProjet) {
	}

	/** version : celle que l'écran a lue. */
	public record SaisieBien(Long version, Bien bien) {
	}

	public record SaisieCout(Long version, Cout cout) {
	}

	public record SaisieFinancement(Long version, BigDecimal apport, Set<OrigineApport> origines, BigDecimal dureeAns) {
	}

	public record Confirmation(Long version, Long versionSituation, Boolean exact) {
	}

	/** Réponse des étapes de la situation. */
	public record Ensemble(Vue dossier, VueSituation situation) {
	}

	/**
	 * confirmeLe : vide si rien n'est confirmé pour les réponses actuelles ; confirmationARefaire : une réponse a changé
	 * depuis. messageSuppression : dernier dossier avec une situation déclarée, ce qu'elle devient. montant : vide tant que les étapes 2 et 3 ne sont pas valides. fraisACompleter : ancienne simulation sans détail.
	 * messageUsure : information, jamais bloquante. decalageMois (CU-605) : début décalé choisi et possible, 0 sinon. plan
	 * (CU-606) : celui de l'étape 9, dès la première confirmation, vide s'il n'est pas calculé.
	 */
	public record Vue(Long id, long version, String statut, Etape etape, List<Etape> aCompleter, OffsetDateTime modifieLe,
			LocalDate effaceLe, OffsetDateTime simuleeLe, boolean fraisACompleter, Bien bien, Cout cout,
			OrigineFrais fraisNotaireOrigine, BigDecimal coutTotal, BigDecimal apport, Set<OrigineApport> origines,
			Integer dureeAns, BigDecimal montant, String messageDateLimite, String messageUsure, String compteRequis,
			OffsetDateTime confirmeLe, boolean confirmationARefaire, String messageSuppression, int decalageMois,
			Contenu plan, ResumeAssurance assurance) {
	}

	/**
	 * CU-606. ouverte : un plan a déjà été validé ; planAJour : il n'est pas à valider de nouveau. type et nomAssureur :
	 * assurance confirmée, vides sinon. contratDepose : cité avant de supprimer le dossier.
	 */
	public record ResumeAssurance(boolean ouverte, boolean planAJour, TypeAssurance type, String nomAssureur, boolean aRevoir,
			boolean contratDepose) {
	}

	@Transactional(readOnly = true)
	public Accueil accueil(String jetonSession) {
		Compte compte = compte(jetonSession);
		UUID cliente = compte.getCustomerId();
		return new Accueil(dossiers.findByCustomerIdOrderByIdDesc(cliente).stream().map(DossiersImmobiliers::resume).toList(),
				simulations.findFirstByCustomerIdOrderByIdDesc(cliente)
						.map(s -> DateMetier.heureDeParis(s.getSimuleeLe())).orElse(null),
				compte.isActif() ? null : COMPTE_REQUIS, Departements.TOUS);
	}

	@Transactional
	@LogMetier(message = "dossier de prêt immobilier commencé", messageEchec = "dossier de prêt immobilier refusé")
	public Vue commencer(String jetonSession, Depart depart) {
		Compte compte = compteActif(jetonSession);
		UUID cliente = compte.getCustomerId();
		Depart choix = depart == null ? new Depart(null, null) : depart;
		if (!Boolean.TRUE.equals(choix.autreProjet()) && !dossiers.findByCustomerIdOrderByIdDesc(cliente).isEmpty()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, AUTRE_PROJET);
		}
		DossierImmobilier dossier = Boolean.TRUE.equals(choix.depuisSimulation())
				? simulations.findFirstByCustomerIdOrderByIdDesc(cliente).map(s -> new DossierImmobilier(s, maintenant()))
						.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, SANS_SIMULATION))
				: new DossierImmobilier(cliente, maintenant());
		return vue(dossiers.save(dossier), compte);
	}

	@Transactional
	public Vue consulter(String jetonSession, long id) {
		Compte compte = compte(jetonSession);
		return vue(lire(compte, id), compte);
	}

	DossierImmobilier lire(Compte compte, long id) {
		return dossiers.findByIdAndCustomerId(id, compte.getCustomerId()).orElseThrow(DossiersImmobiliers::introuvable);
	}

	/** Étape 1. Les frais de notaire estimés suivent le nouveau bien ; un montant saisi par la cliente est gardé. */
	@Transactional
	@LogMetier(message = "projet immobilier décrit", messageEchec = "projet immobilier refusé")
	public Vue decrire(String jetonSession, long id, SaisieBien saisie) {
		Compte compte = compteActif(jetonSession);
		DossierImmobilier dossier = modifiable(compte, id, saisie == null ? null : saisie.version());
		Bien bien = normaliser(saisie == null || saisie.bien() == null ? Bien.VIDE : saisie.bien());
		refuserSi(controler(bien));
		dossier.decrire(bien);
		if (dossier.getFraisNotaireOrigine() != null) {
			boolean estimes = dossier.getFraisNotaireOrigine() == OrigineFrais.ESTIMES;
			Cout cout = normaliser(bien, estimes ? dossier.getCout().avecNotaire(null) : dossier.getCout());
			Controle controle = simulateur.controler(demande(dossier, cout, null));
			dossier.chiffrer(controle.estimation() == null ? cout : cout.avecNotaire(controle.estimation().total()),
					dossier.getFraisNotaireOrigine());
		}
		return enregistrer(dossier, Etape.PROJET, compte);
	}

	/** Étape 2, avec les règles du simulateur : frais de notaire vides, ils sont estimés avec les taux du jour. */
	@Transactional
	@LogMetier(message = "coût du projet immobilier enregistré", messageEchec = "coût du projet immobilier refusé")
	public Vue chiffrer(String jetonSession, long id, SaisieCout saisie) {
		Compte compte = compteActif(jetonSession);
		DossierImmobilier dossier = modifiable(compte, id, saisie == null ? null : saisie.version());
		Cout cout = normaliser(dossier.getBien(), saisie == null || saisie.cout() == null ? Cout.VIDE : saisie.cout());
		Controle controle = simulateur.controler(demande(dossier, cout, null));
		refuserSi(seulement(controle.champs(), CHAMPS_COUT));
		boolean estimes = controle.estimation() != null;
		dossier.chiffrer(new Cout(cout.prix(), zero(cout.travaux()), zero(cout.fraisAgence()),
				estimes ? controle.estimation().total() : cout.fraisNotaire(), cout.proprietaireRecent()),
				estimes ? OrigineFrais.ESTIMES : OrigineFrais.SAISIS);
		return enregistrer(dossier, Etape.COUT, compte);
	}

	/** Étape 3, avec les limites du simulateur. */
	@Transactional
	@LogMetier(message = "apport et durée enregistrés", messageEchec = "apport et durée refusés")
	public Vue financer(String jetonSession, long id, SaisieFinancement saisie) {
		Compte compte = compteActif(jetonSession);
		DossierImmobilier dossier = modifiable(compte, id, saisie == null ? null : saisie.version());
		SaisieFinancement recue = saisie == null ? new SaisieFinancement(null, null, null, null) : saisie;
		BigDecimal apport = zero(recue.apport());
		Set<OrigineApport> origines = apport.signum() == 0 || recue.origines() == null ? Set.of() : recue.origines();
		refuserSi(controlerFinancement(dossier, apport, origines, recue.dureeAns()));
		dossier.financer(apport, origines, recue.dureeAns().intValueExact());
		return enregistrer(dossier, Etape.FINANCEMENT, compte);
	}

	/** banque : lue avant, hors de cette transaction ({@link BanqueCliente}). */
	@Transactional
	public VueSituation consulterSituation(String jetonSession, long id, Banque banque) {
		return situation(lire(compte(jetonSession), id), banque);
	}

	/** Étape 4. */
	@Transactional
	@LogMetier(message = "revenus détaillés déclarés", messageEchec = "déclaration des revenus détaillés refusée")
	public Ensemble declarerRevenus(String jetonSession, long id, SaisieRevenus saisie, Banque banque) {
		return declarer(jetonSession, id, saisie.version(), Etape.REVENUS, banque,
				dossier -> situations.declarerRevenus(dossier, saisie));
	}

	/** Étape 5. */
	@Transactional
	@LogMetier(message = "crédits et logement déclarés", messageEchec = "déclaration des crédits et du logement refusée")
	public Ensemble declarerCharges(String jetonSession, long id, SaisieCharges saisie, Banque banque) {
		return declarer(jetonSession, id, saisie.version(), Etape.CHARGES, banque,
				dossier -> situations.declarerCharges(dossier, saisie));
	}

	/** Étape 6. */
	@Transactional
	@LogMetier(message = "épargne et foyer déclarés", messageEchec = "déclaration de l'épargne et du foyer refusée")
	public Ensemble declarerEpargne(String jetonSession, long id, SaisieEpargnes saisie, Banque banque) {
		return declarer(jetonSession, id, saisie.version(), Etape.EPARGNE, banque,
				dossier -> situations.declarerEpargne(dossier, saisie, banque));
	}

	/** « Je confirme que ces informations sont exactes ». Le dossier reste en préparation. */
	@Transactional
	@LogMetier(message = "informations du dossier confirmées", messageEchec = "confirmation du dossier refusée")
	public Ensemble confirmer(String jetonSession, long id, Confirmation saisie, Banque banque) {
		Compte compte = compteActif(jetonSession);
		DossierImmobilier dossier = modifiable(compte, id, saisie.version());
		long versionSituation = situations.version(dossier.getCustomerId());
		if (saisie.versionSituation() == null || saisie.versionSituation() != versionSituation) {
			throw new DemandeRefusee(HttpStatus.PRECONDITION_FAILED, SituationsDeclarees.VERSION_DEPASSEE);
		}
		refuserSi(Boolean.TRUE.equals(saisie.exact()) ? Map.of() : Map.of("exact", CONFIRMATION));
		if (!aCompleter(dossier).isEmpty()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CONFIRMATION_IMPOSSIBLE);
		}
		if (situations.soldeInsuffisant(dossier, banque)) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT);
		}
		dossier.confirmer(versionSituation, maintenant());
		return new Ensemble(vue(dossier, compte), situation(dossier, banque));
	}

	/** Enregistrer la situation repousse aussi la date d'effacement du dossier. */
	private Ensemble declarer(String jetonSession, long id, Long versionLue, Etape etape, Banque banque,
			Consumer<DossierImmobilier> declaration) {
		Compte compte = compteActif(jetonSession);
		DossierImmobilier dossier = modifiable(compte, id, versionLue);
		declaration.accept(dossier);
		return new Ensemble(enregistrer(dossier, etape, compte), situation(dossier, banque));
	}

	/** Après confirmation à l'écran ; possible même si le compte est clôturé. */
	@Transactional
	@LogMetier(message = "dossier de prêt immobilier supprimé", messageEchec = "suppression du dossier refusée")
	public void supprimer(String jetonSession, long id) {
		UUID cliente = compte(jetonSession).getCustomerId();
		DossierImmobilier dossier = dossiers.verrouiller(id, cliente).orElseThrow(DossiersImmobiliers::introuvable);
		dossiers.tracerSuppression(id, maintenant());
		dossiers.delete(dossier);
	}

	Compte compte(String jetonSession) {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
		return comptes.compteCourant(jetonSession);
	}

	Compte compteActif(String jetonSession) {
		Compte compte = compte(jetonSession);
		if (!compte.isActif()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, COMPTE_REQUIS);
		}
		return compte;
	}

	DossierImmobilier modifiable(Compte compte, long id, Long versionLue) {
		DossierImmobilier dossier = dossiers.verrouiller(id, compte.getCustomerId())
				.orElseThrow(DossiersImmobiliers::introuvable);
		if (versionLue == null || versionLue != dossier.getVersion()) {
			throw new DemandeRefusee(HttpStatus.PRECONDITION_FAILED, VERSION_DEPASSEE);
		}
		return dossier;
	}

	/** Dossier d'une autre cliente, supprimé ou inconnu : même réponse. */
	private static DemandeRefusee introuvable() {
		return new DemandeRefusee(HttpStatus.NOT_FOUND, INTROUVABLE);
	}

	private Vue enregistrer(DossierImmobilier dossier, Etape faite, Compte compte) {
		dossier.enregistrer(faite, maintenant());
		return vue(dossier, compte);
	}

	static void refuserSi(Map<String, String> champs) {
		if (!champs.isEmpty()) {
			throw new SimulationImmoRefusee(SimulateurImmobilier.SAISIE_A_VERIFIER, champs);
		}
	}

	/** Les réponses qui ne concernent plus ce bien sont retirées. */
	private static Bien normaliser(Bien b) {
		boolean ancien = b.natureBien() == NatureBien.ANCIEN;
		return new Bien(b.avancement(), b.natureBien(), b.usage(), ancien ? b.departement() : null,
				b.commune() == null || b.commune().isBlank() ? null : b.commune().strip(), b.surface(),
				ancien ? b.dpe() : null, b.usage() == UsageBien.LOCATION ? b.loyerPrevu() : null,
				b.avancement() == Avancement.SIGNE ? b.dateLimite() : null);
	}

	/** La question du premier achat n'est posée que pour une résidence principale dans l'ancien. */
	private static Cout normaliser(Bien b, Cout c) {
		boolean demandee = b.natureBien() == NatureBien.ANCIEN && b.usage() == UsageBien.RESIDENCE_PRINCIPALE;
		return new Cout(c.prix(), c.travaux(), c.fraisAgence(), c.fraisNotaire(),
				demandee ? c.proprietaireRecent() : null);
	}

	private Map<String, String> controler(Bien b) {
		Map<String, String> champs = new LinkedHashMap<>();
		boolean precis = b.avancement() == Avancement.OFFRE_ACCEPTEE || b.avancement() == Avancement.SIGNE;
		SimulateurImmobilier.exiger(champs, "avancement", b.avancement() != null, SimulateurImmobilier.CHOIX);
		if (b.avancement() == Avancement.SIGNE) {
			SimulateurImmobilier.exiger(champs, "dateLimite", b.dateLimite() != null, DATE_LIMITE);
			SimulateurImmobilier.exiger(champs, "dateLimite",
					b.dateLimite() == null || !b.dateLimite().isBefore(dateMetier.aujourdhui()), DATE_PASSEE);
		}
		SimulateurImmobilier.exiger(champs, "natureBien", b.natureBien() != null, SimulateurImmobilier.CHOIX);
		SimulateurImmobilier.exiger(champs, "usage", b.usage() != null, SimulateurImmobilier.CHOIX);
		SimulateurImmobilier.exiger(champs, "loyerPrevu", b.usage() != UsageBien.LOCATION
				|| b.loyerPrevu() != null && b.loyerPrevu().signum() > 0, LOYER);
		SimulateurImmobilier.exiger(champs, "loyerPrevu", SimulateurImmobilier.valide(b.loyerPrevu()),
				SimulateurImmobilier.MONTANT);
		SimulateurImmobilier.exiger(champs, "departement",
				b.natureBien() != NatureBien.ANCIEN || SimulateurImmobilier.existe(b.departement()),
				SimulateurImmobilier.DEPARTEMENT);
		SimulateurImmobilier.exiger(champs, "commune", !precis || b.commune() != null, COMMUNE);
		SimulateurImmobilier.exiger(champs, "commune", b.commune() == null || b.commune().length() <= COMMUNE_MAX,
				COMMUNE_LONGUE);
		SimulateurImmobilier.exiger(champs, "surface", b.surface() == null ? !precis
				: b.surface().compareTo(BigDecimal.ONE) >= 0 && b.surface().compareTo(SURFACE_MAX) <= 0
						&& b.surface().stripTrailingZeros().scale() <= 2, SURFACE);
		return champs;
	}

	private Map<String, String> controlerFinancement(DossierImmobilier dossier, BigDecimal apport,
			Set<OrigineApport> origines, BigDecimal duree) {
		Map<String, String> champs = new LinkedHashMap<>();
		boolean chiffre = dossier.getCout().prix() != null && dossier.getCout().fraisNotaire() != null;
		var p = dossier.projet(chiffre ? dossier.getCout() : dossier.getCout().avecNotaire(BigDecimal.ZERO));
		Controle controle = simulateur.controler(new Demande(new SimulateurImmobilier.Projet(p.typeBien(), p.usage(),
				p.prix(), p.travaux(), p.fraisAgence(), p.fraisNotaire(), p.departement(), p.proprietaireRecent(), apport),
				duree, null, null));
		champs.putAll(seulement(controle.champs(), CHAMPS_FINANCEMENT));
		// 26 ou 27 ans avec un début décalé possible : le texte du simulateur ne convient pas ici.
		champs.replace(CHAMP_DUREE, SimulateurImmobilier.DUREE_DECALEE, DUREE_LIMITEE);
		SimulateurImmobilier.exiger(champs, "origines", apport.signum() <= 0 || !origines.isEmpty(), ORIGINES);
		SimulateurImmobilier.exiger(champs, "montant", chiffre, COUT_D_ABORD);
		return champs;
	}

	private static Demande demande(DossierImmobilier dossier, Cout cout, BigDecimal duree) {
		return new Demande(dossier.projet(cout), duree, null, null);
	}

	private static Map<String, String> seulement(Map<String, String> champs, Set<String> gardes) {
		Map<String, String> retenus = new LinkedHashMap<>(champs);
		retenus.keySet().retainAll(gardes);
		return retenus;
	}

	/** Étapes à remplir ou à corriger, d'après ce qui est enregistré ; rien n'est estimé ici. */
	private List<Etape> aCompleter(DossierImmobilier d) {
		Cout cout = d.getCout();
		boolean coutValide = d.getFraisNotaireOrigine() != null && cout.fraisNotaire() != null && cout.fraisAgence() != null
				&& seulement(simulateur.controler(demande(d, cout, null)).champs(), CHAMPS_COUT).isEmpty();
		boolean financementValide = d.getApport() != null && d.getDureeAns() != null && controlerFinancement(d,
				d.getApport(), d.getOrigines(), BigDecimal.valueOf(d.getDureeAns())).isEmpty();
		Map<Etape, Boolean> valides = new LinkedHashMap<>();
		valides.put(Etape.PROJET, controler(d.getBien()).isEmpty());
		valides.put(Etape.COUT, coutValide);
		valides.put(Etape.FINANCEMENT, financementValide);
		return Stream.concat(valides.entrySet().stream().filter(e -> !e.getValue()).map(Map.Entry::getKey),
				situations.aCompleter(d).stream()).toList();
	}

	/** Taux d'effort avec la mensualité la plus élevée, décalage et assurance choisis compris : le même à toutes les étapes. */
	VueSituation situation(DossierImmobilier d, Banque banque) {
		Calcul calcul = financement.calculer(d, montant(d));
		Contenu plan = financement.montre(d, calcul);
		return situations.vue(d, plan == null ? null : plan.mensualiteMax(), calcul.indisponible(), banque);
	}

	/** Montant du prêt ; vide tant que le coût et le financement ne sont pas valides. */
	BigDecimal montant(DossierImmobilier d) {
		List<Etape> manque = aCompleter(d);
		return manque.contains(Etape.COUT) || manque.contains(Etape.FINANCEMENT) ? null
				: d.projet(d.getCout()).coutTotal().subtract(d.getApport());
	}

	/** CU-605 : décalage choisi, 0 si le projet actuel ne le permet pas. */
	private static int decalage(DossierImmobilier d, boolean chiffre) {
		return chiffre && d.projet(d.getCout()).debutDecalePossible() ? d.getDecalageMois() : 0;
	}

	Vue vue(DossierImmobilier d, Compte compte) {
		List<Etape> aCompleter = aCompleter(d);
		boolean chiffre = !aCompleter.contains(Etape.COUT);
		boolean finance = chiffre && !aCompleter.contains(Etape.FINANCEMENT);
		BigDecimal coutTotal = chiffre ? d.projet(d.getCout()).coutTotal() : null;
		BigDecimal montant = finance ? coutTotal.subtract(d.getApport()) : null;
		boolean confirme = d.estConfirme(situations.version(d.getCustomerId()));
		Calcul calcul = financement.calculer(d, montant);
		return new Vue(d.getId(), d.getVersion(), d.getStatut(), d.getEtape(), aCompleter,
				DateMetier.heureDeParis(d.getModifieLe()), d.getEffaceLe(),
				d.getSimuleeLe() == null ? null : DateMetier.heureDeParis(d.getSimuleeLe()),
				d.getSimuleeLe() != null && d.getFraisNotaireOrigine() == null, d.getBien(), d.getCout(),
				d.getFraisNotaireOrigine(), coutTotal, d.getApport(), Set.copyOf(d.getOrigines()), d.getDureeAns(), montant,
				messageDateLimite(d.getBien().dateLimite()), messageUsure(calcul.contenu()), compte.isActif() ? null : COMPTE_REQUIS,
				confirme ? DateMetier.heureDeParis(d.getConfirmeLe()) : null, !confirme && d.getConfirmeLe() != null,
				messageSuppression(d.getCustomerId()), decalage(d, chiffre),
				d.getConfirmeLe() == null ? null : financement.montre(d, calcul), assurance(d, compte, montant, calcul));
	}

	private ResumeAssurance assurance(DossierImmobilier d, Compte compte, BigDecimal montant, Calcul calcul) {
		Optional<PlanFinancement> valide = financement.valide(d);
		boolean aJour = valide.filter(p -> FinancementDossier.planARevalider(d, calcul, p.getContenu()).isEmpty()).isPresent();
		AssuranceEmprunteur choisie = financement.confirmee(d).orElse(null);
		boolean aRevoir = choisie != null && !financement.assuranceARevoir(choisie, d, compte, montant, calcul).isEmpty();
		return new ResumeAssurance(valide.isPresent(), aJour, choisie == null ? null : choisie.getType(),
				choisie == null ? null : choisie.getNomAssureur(), aRevoir, financement.contratDepose(d));
	}

	/** Seulement pour le dernier dossier : la situation déclarée est gardée 12 mois après la dernière déclaration. */
	private String messageSuppression(UUID cliente) {
		LocalDate effacee = situations.effaceeLe(cliente);
		if (effacee == null || dossiers.findByCustomerIdOrderByIdDesc(cliente).size() > 1) {
			return null;
		}
		return effacee.isAfter(dateMetier.aujourdhui())
				? "Votre situation (revenus, crédits, épargne et foyer) est gardée jusqu'au " + effacee.format(JOUR)
						+ " pour un prochain projet, puis effacée."
				: "Votre situation (revenus, crédits, épargne et foyer), déclarée il y a plus de 12 mois, sera aussi effacée.";
	}

	private static Resume resume(DossierImmobilier d) {
		return new Resume(d.getId(), d.getBien().natureBien(), d.getBien().commune(), d.getCout().prix(),
				DateMetier.heureDeParis(d.getModifieLe()), d.getEffaceLe(), d.getBien().dateLimite());
	}

	/** À 30 jours exactement, aucun message. */
	private String messageDateLimite(LocalDate limite) {
		if (limite == null) {
			return null;
		}
		long jours = ChronoUnit.DAYS.between(dateMetier.aujourdhui(), limite);
		if (jours < 0) {
			return DELAI_PASSE;
		}
		return jours < DELAI_COURT_JOURS ? DELAI_COURT : null;
	}

	/** Avec une caution, comme le simulateur sans autre choix. Barème absent ou périmé : aucun message. */
	private static String messageUsure(Contenu plan) {
		return plan == null || !plan.depasseUsure() ? null
				: "Aux taux du jour et avec une caution, le TAEG estimé de ce prêt (" + TauxUsure.libelle(plan.taegPct())
						+ ") dépasse le taux maximum autorisé, appelé taux d'usure (" + TauxUsure.libelle(plan.tauxUsurePct())
						+ "). Vous pouvez continuer votre dossier : les taux peuvent changer, et une autre durée ou une autre "
						+ "garantie peut modifier ce calcul.";
	}

	private static BigDecimal zero(BigDecimal montant) {
		return montant == null ? BigDecimal.ZERO : montant;
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
