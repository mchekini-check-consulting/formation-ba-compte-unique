package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;

/**
 * PER-08 (CU-315), décisions PO du 04/12/2026 : fonctions publiques du module Fiscalité (ADR-001).
 * <ul>
 * <li>Situation fiscale : plafond d'épargne retraite (montant de l'avis d'imposition, sans limite haute), année des
 * versements concernés et TMI, avec un historique daté ; sans saisie, ceux du dernier questionnaire validé (B).</li>
 * <li>Part déductible d'un versement PER (versement initial de souscription ou versement libre) = montant dans la limite
 * du plafond restant, c'est-à-dire le plafond moins les parts déductibles des versements PER signés de l'année, tous
 * contrats de la cliente (1, 1a, 1b).</li>
 * <li>Tous les versements PER signés comptent, même avant la story ou interrupteur désactivé (CU-564, PO 22/12/2026,
 * qui annule la décision 1c du 04/12/2026) : voir {@link #reprendre}.</li>
 * <li>Plafond de l'année d'encaissement : calcul normal ; de l'année précédente : calcul avec ce plafond et message ; plus
 * ancien (ou absent) : part déductible nulle et invitation à le saisir (C) ; d'une année future : traité comme non
 * saisi, avec un message dédié (PO, 04/12/2026).</li>
 * <li>Non déductible à partir du jour des 70 ans, âge à la date d'encaissement (G). Économie estimée = part déductible ×
 * TMI, au centime (H). Année de rattachement = année de la date d'encaissement.</li>
 * <li>Estimation enregistrée au récapitulatif, contrôlée puis rendue définitive à la signature : un calcul différent
 * (plafond, TMI ou autre versement signé entre-temps) refuse la signature (F).</li>
 * </ul>
 * Aucune donnée de l'exécution, du registre ni des positions ; l'assurance vie n'est pas concernée.
 */
@Loggable
@Service
public class Fiscalite {

	public static final String INTERRUPTEUR = "situation-fiscale";
	/** CU-572 : une année passée n'a pas de plafond restant. */
	static final String INFORMATION_ANNEE_PASSEE = "Ces montants sont une estimation. La déduction n'est pas automatique : "
			+ "c'est vous qui la déclarez sur votre déclaration de revenus.";
	public static final String INFORMATION = INFORMATION_ANNEE_PASSEE
			+ " Le plafond restant ne tient compte que de vos versements chez Hi-Tech Bank.";
	public static final String MESSAGE_70_ANS = "À partir de 70 ans, vos versements sur le PER ne sont plus déductibles "
			+ "de votre revenu imposable.";
	public static final String MESSAGE_PLAFOND_NON_SAISI = "Vous n'avez pas saisi votre plafond d'épargne retraite : la "
			+ "part déductible est nulle. Saisissez le montant indiqué sur votre avis d'imposition pour l'estimer.";
	static final String MESSAGE_PLAFOND = "Saisissez le montant indiqué sur votre avis d'imposition";
	static final String MESSAGE_ANNEE = "Saisissez l'année indiquée sur votre avis d'imposition.";
	static final String MESSAGE_TMI = "Choisissez votre taux marginal d'imposition.";
	static final String INDISPONIBLE = "La situation fiscale sera bientôt disponible.";
	static final String QUESTIONNAIRE = "QUESTIONNAIRE";
	static final String SAISIE = "SAISIE";
	static final String AVIS_IMPOSITION = "AVIS_IMPOSITION";
	static final Set<String> METHODES = Set.of("TEXTE", "OCR");
	/** Noms des champs reçus (corps de l'import, refus par champ). */
	static final String CHAMP_PLAFOND = "plafondEuros";
	static final String CHAMP_ANNEE = "anneePlafond";
	static final String CHAMP_TMI = "tmi";
	static final String CHAMP_METHODE = "methode";
	static final Set<String> CHAMPS_IMPORT = Set.of(CHAMP_PLAFOND, CHAMP_ANNEE, CHAMP_TMI, CHAMP_METHODE);
	static final String MESSAGE_CHAMP_INTERDIT = "Seuls le plafond, l'année, la TMI et la méthode de lecture sont "
			+ "acceptés.";
	static final String MESSAGE_METHODE = "Méthode de lecture inconnue.";
	static final Set<Integer> TMI = Set.of(0, 11, 30, 41, 45);
	static final short COMPARTIMENT_VOLONTAIRE = 1;
	private static final int AGE_SEUIL = 70;
	private static final BigDecimal CENT = BigDecimal.valueOf(100);
	private static final Pattern MONTANT = Pattern.compile("\\d+([.]\\d{1,2})?");

	public enum Origine {
		SOUSCRIPTION, VERSEMENT_LIBRE
	}

	public enum Motif {
		APRES_70_ANS, PLAFOND_NON_SAISI, PLAFOND_ANNEE_PRECEDENTE, PLAFOND_ANNEE_FUTURE
	}

	/** Part déductible d'un versement PER, affichée au récapitulatif (« estimation ») puis enregistrée. */
	public record Estimation(BigDecimal montant, LocalDate dateEncaissement, int annee, BigDecimal partDeductible,
			BigDecimal partNonDeductible, Integer tmi, BigDecimal plafond, Integer anneePlafond, BigDecimal plafondRestant,
			BigDecimal economieEstimee, Motif motif, String message, String information) {
	}

	/**
	 * Une valeur de la situation fiscale : saisie sur la page (SAISIE) ou reprise du questionnaire (QUESTIONNAIRE). id : ligne
	 * enregistrée, renvoyée par l'écran du profil (CU-570) ; vide pour le questionnaire.
	 */
	public record Situation(BigDecimal plafondEuros, Integer anneePlafond, Integer tmi, OffsetDateTime saisieLe,
			String origine, String methode, Long id) {
	}

	/** Versement signé ; CU-569 : montant d'origine, total remboursé et parts après remboursement. */
	public record VersementAnnee(LocalDate dateEncaissement, String numeroContrat, BigDecimal montant,
			BigDecimal montantRembourse, BigDecimal partDeductible, BigDecimal partNonDeductible) {
	}

	/** Page « Ma situation fiscale ». */
	public record Vue(Situation enVigueur, List<Situation> historique, int annee, List<VersementAnnee> versements,
			BigDecimal totalDeductible, BigDecimal plafondRestant, BigDecimal economieEstimee, String message,
			String information, boolean apres70Ans, List<Integer> annees) {
	}

	/** CU-572 : versements PER signés d'une année proposée à la cliente (Vue.annees). */
	public record AnneeVersements(int annee, List<VersementAnnee> versements, BigDecimal totalDeductible,
			BigDecimal economieEstimee, String information) {
	}

	/**
	 * CU-545 : valeurs lues sur l'avis d'imposition et confirmées par la cliente. Rien d'autre n'est accepté (ni revenu, ni
	 * nombre de parts, ni identité) : un champ en plus refuse l'enregistrement.
	 */
	public record Import(String plafondEuros, Integer anneePlafond, Integer tmi, String methode) {

		/** Corps reçu : seuls les champs de CHAMPS_IMPORT sont acceptés ; sa valeur n'est jamais reprise dans un message. */
		public static Import depuis(Map<String, Object> corps) {
			if (corps == null) {
				return new Import(null, null, null, null);
			}
			if (!CHAMPS_IMPORT.containsAll(corps.keySet())) {
				throw new SaisieRefusee(Map.of("corps", MESSAGE_CHAMP_INTERDIT));
			}
			Object plafond = corps.get(CHAMP_PLAFOND);
			return new Import(plafond == null ? null : plafond.toString(), entier(corps.get(CHAMP_ANNEE)),
					entier(corps.get(CHAMP_TMI)), corps.get(CHAMP_METHODE) instanceof String m ? m : null);
		}

		private static Integer entier(Object valeur) {
			return valeur instanceof Integer i ? i : null;
		}

	}

	/** Saisie de la page ; plafond en texte pour refuser proprement une saisie non numérique. */
	public record Saisie(String plafondEuros, Integer anneePlafond, Integer tmi) {
	}

	/** Saisie refusée : message par champ (plafondEuros, anneePlafond, tmi). */
	public static class SaisieRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final transient Map<String, String> champs;

		SaisieRefusee(Map<String, String> champs) {
			super(champs.values().iterator().next());
			this.champs = champs;
		}

		public Map<String, String> getChamps() {
			return champs;
		}

	}

	private final SituationFiscaleRepository situations;
	private final VersementPerRepository versements;
	private final ProfilClientService profils;
	private final CompteService comptes;
	private final DossierRepository dossiers;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	public Fiscalite(SituationFiscaleRepository situations, VersementPerRepository versements,
			ProfilClientService profils, CompteService comptes, DossierRepository dossiers, DateMetier dateMetier,
			Fonctionnalites fonctionnalites) {
		this.situations = situations;
		this.versements = versements;
		this.profils = profils;
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	/** Interrupteur « situation-fiscale » : désactivé, rien n'est calculé ni enregistré. */
	public boolean active() {
		return Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR));
	}

	/**
	 * Récapitulatif : calcule l'estimation et l'enregistre (« estimée ») pour la contrôler à la signature. Versement
	 * déjà signé : son enregistrement définitif. Interrupteur désactivé : null.
	 */
	@Transactional
	public Estimation estimer(UUID cliente, LocalDate naissance, Origine origine, String reference,
			String numeroContrat, BigDecimal montant, LocalDate encaissement) {
		if (!active()) {
			return null;
		}
		versements.verrouillerCliente(cliente.toString());
		Optional<VersementPer> existant = versements.verrouiller(origine.name(), reference);
		if (existant.isPresent() && existant.get().estSigne()) {
			return estimation(existant.get());
		}
		Estimation estimation = calculer(cliente, naissance, montant, encaissement);
		enregistrer(existant.orElseGet(() -> new VersementPer(cliente, origine, reference)), estimation, numeroContrat);
		return estimation;
	}

	/** Estimation enregistrée d'un versement (estimée ou signée), vide si aucune ou interrupteur désactivé. */
	@Transactional(readOnly = true)
	public Optional<Estimation> lire(Origine origine, String reference) {
		if (!active()) {
			return Optional.empty();
		}
		return versements.findByOrigineAndReference(origine.name(), reference).map(Fiscalite::estimation);
	}

	/**
	 * Signature, avant le débit (F) : recalcule à la date d'encaissement. Même résultat que le récapitulatif : true. Sinon
	 * l'estimation enregistrée est remplacée (nouveau récapitulatif) et false : la signature est refusée, rien n'est
	 * débité. Le verrou de la cliente est gardé jusqu'à la fin de la transaction : deux signatures simultanées ne
	 * consomment jamais deux fois le même plafond (1b).
	 */
	@Transactional
	public boolean confirmer(UUID cliente, LocalDate naissance, Origine origine, String reference,
			String numeroContrat, BigDecimal montant, LocalDate encaissement) {
		if (!active()) {
			return true;
		}
		versements.verrouillerCliente(cliente.toString());
		Optional<VersementPer> existant = versements.verrouiller(origine.name(), reference);
		if (existant.isPresent() && existant.get().estSigne()) {
			return true;
		}
		Estimation estimation = calculer(cliente, naissance, montant, encaissement);
		if (existant.isPresent() && meme(existant.get(), estimation)) {
			return true;
		}
		enregistrer(existant.orElseGet(() -> new VersementPer(cliente, origine, reference)), estimation, numeroContrat);
		return false;
	}

	/** Signature, après le débit : l'estimation confirmée devient définitive (compte dans le plafond de l'année). */
	@Transactional
	public void signer(Origine origine, String reference, String numeroContrat) {
		if (!active()) {
			return;
		}
		versements.verrouiller(origine.name(), reference).ifPresent(v -> {
			v.signer(numeroContrat);
			versements.save(v);
		});
	}

	/** CU-564 : versement PER signé et débité, tel que le connaît le module qui l'a enregistré. */
	public record VersementSigne(UUID cliente, Origine origine, String reference, String numeroContrat,
			BigDecimal montant, LocalDate encaissement, OffsetDateTime signeLe) {
	}

	/** CU-564 : références des versements déjà enregistrés comme signés. */
	@Transactional(readOnly = true)
	public Set<String> referencesSignees(Origine origine) {
		return versements.referencesSignees(origine.name());
	}

	/**
	 * CU-564 : enregistre un versement signé qui ne l'a pas été à sa signature. Mêmes règles que les autres, avec la
	 * situation fiscale de la date de signature ; le plafond restant tient compte de tous les versements déjà signés de
	 * l'année, même plus récents. Une ligne « estimée » est complétée, une ligne signée jamais modifiée. Le verrou de la
	 * cliente évite de compter deux fois si deux instances reprennent en même temps. Vrai si le versement a été repris.
	 */
	@Transactional
	public boolean reprendre(VersementSigne v, LocalDate naissance) {
		if (!active()) {
			return false;
		}
		versements.verrouillerCliente(v.cliente().toString());
		Optional<VersementPer> existant = versements.verrouiller(v.origine().name(), v.reference());
		if (existant.isPresent() && existant.get().estSigne()) {
			return false;
		}
		BigDecimal deja = deductiblesSignes(v.cliente(), v.encaissement().getYear());
		VersementPer ligne = existant.orElseGet(() -> new VersementPer(v.cliente(), v.origine(), v.reference()));
		ligne.signer(v.numeroContrat());
		enregistrer(ligne, calculer(v.montant(), v.encaissement(), naissance, situationLe(v.cliente(), v.signeLe()), deja),
				v.numeroContrat());
		return true;
	}

	/** CU-569 : versement PER débité puis remboursé, en tout ou partie, sur le compte courant. */
	public record VersementRembourse(UUID cliente, Origine origine, String reference, BigDecimal montant,
			OffsetDateTime le) {
	}

	/** CU-569 : total déjà compté comme remboursé, par référence de versement. */
	@Transactional(readOnly = true)
	public Map<String, BigDecimal> remboursementsComptes(Origine origine) {
		return versements.rembourses(origine.name()).stream()
				.collect(Collectors.toMap(VersementPer::getReference, VersementPer::getMontantRembourse));
	}

	/**
	 * CU-569 : compte le total remboursé d'un versement signé, dans l'année de ce versement. Un total et non un ajout :
	 * rejouable sans compter deux fois. Les autres versements ne sont pas recalculés. Vrai si le total a changé.
	 */
	@Transactional
	public boolean rembourser(UUID cliente, Origine origine, String reference, BigDecimal total) {
		if (!active()) {
			return false;
		}
		versements.verrouillerCliente(cliente.toString());
		return versements.verrouiller(origine.name(), reference).filter(VersementPer::estSigne)
				.map(v -> v.rembourser(total)).orElse(false);
	}

	/**
	 * CU-564 : situation en vigueur à cette date (dernière saisie, sinon dernier questionnaire), à défaut la plus ancienne
	 * connue. Valeurs complètes seulement (plafond, année et TMI) ; null si aucune.
	 */
	private Situation situationLe(UUID cliente, OffsetDateTime le) {
		List<Situation> connues = new ArrayList<>(saisies(cliente));
		profils.versionsDe(cliente).stream().map(Fiscalite::duQuestionnaire)
				.filter(s -> s != null && s.anneePlafond() != null && s.tmi() != null).forEach(connues::add);
		return connues.stream().filter(s -> !s.saisieLe().isAfter(le)).findFirst()
				.or(() -> connues.stream().min(Comparator.comparing(Situation::saisieLe))).orElse(null);
	}

	/** Page « Ma situation fiscale » de la cliente connectée. */
	@Transactional(readOnly = true)
	public Vue situation(String jetonSession) {
		exigerActive();
		Compte compte = comptes.compteCourant(jetonSession);
		return vue(compte.getCustomerId(), naissance(compte));
	}

	/**
	 * CU-572 : versements d'une année proposée ; toute autre année est refusée. Année passée : économie = somme des
	 * économies des versements, chacune avec la TMI de sa signature (0 € sans TMI), jamais la TMI en vigueur.
	 */
	@Transactional(readOnly = true)
	public AnneeVersements versements(String jetonSession, int annee) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		int enCours = dateMetier.aujourdhui().getYear();
		if (!annees(cliente, enCours).contains(annee)) {
			throw new DemandeRefusee(HttpStatus.NOT_FOUND,
					"Vous n'avez pas de versement PER signé en " + annee + ". Choisissez une autre année.");
		}
		List<VersementPer> signes = signes(cliente, annee);
		BigDecimal total = totalDeductible(signes);
		boolean passee = annee != enCours;
		BigDecimal economie = passee
				? Arrondi.euros(signes.stream().map(VersementPer::getEconomieEstimee).reduce(BigDecimal.ZERO, BigDecimal::add))
				: economieEnVigueur(total, enVigueur(cliente));
		return new AnneeVersements(annee, affiches(signes), total, economie,
				passee ? INFORMATION_ANNEE_PASSEE : INFORMATION);
	}

	/** Année en cours et années passées avec un versement signé, de la plus récente à la plus ancienne. */
	private List<Integer> annees(UUID cliente, int enCours) {
		return Stream.concat(Stream.of(enCours), versements.anneesSignees(cliente).stream().filter(a -> a < enCours))
				.sorted(Comparator.reverseOrder()).toList();
	}

	/**
	 * Nouvelle situation (D) : plafond positif ou nul, sans limite haute ; année de l'avis en cours ou précédente ; TMI de
	 * la liste. Ajoutée à l'historique, jamais d'écrasement ; elle devient la valeur en vigueur.
	 */
	@Transactional
	@LogMetier(message = "situation fiscale mise à jour", messageEchec = "situation fiscale refusée")
	public Vue saisir(String jetonSession, Saisie saisie) {
		exigerActive();
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		Saisie s = saisie == null ? new Saisie(null, null, null) : saisie;
		Map<String, String> erreurs = erreurs(s.plafondEuros(), s.anneePlafond(), s.tmi());
		if (!erreurs.isEmpty()) {
			throw new SaisieRefusee(erreurs);
		}
		versements.verrouillerCliente(compte.getCustomerId().toString()); // CU-570 : jamais en même temps que le profil
		situations.save(new SituationFiscale(compte.getCustomerId(), montant(s.plafondEuros()), s.anneePlafond(),
				s.tmi(), dateMetier.maintenant().toOffsetDateTime()));
		return vue(compte.getCustomerId(), naissance(compte));
	}

	/**
	 * CU-545 (PER-26) : nouvelle version de la situation fiscale depuis l'avis d'imposition lu dans le navigateur, après
	 * confirmation de la cliente. Mêmes contrôles que la saisie (D), plus la méthode de lecture (TEXTE ou OCR). Le log ne
	 * porte que l'identifiant interne de la cliente, la méthode et l'année : aucun montant ni donnée de l'avis.
	 */
	@Transactional
	@LogMetier(message = "situation fiscale importée depuis l'avis", messageEchec = "import de l'avis refusé")
	public Vue importer(String jetonSession, Import avis) {
		exigerActive();
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		Map<String, String> erreurs = erreurs(avis.plafondEuros(), avis.anneePlafond(), avis.tmi());
		if (avis.methode() == null || !METHODES.contains(avis.methode())) {
			erreurs.put(CHAMP_METHODE, MESSAGE_METHODE);
		} else {
			Activite.methode(avis.methode());
		}
		if (avis.anneePlafond() != null) {
			Activite.annee(avis.anneePlafond());
		}
		if (!erreurs.isEmpty()) {
			throw new SaisieRefusee(erreurs);
		}
		versements.verrouillerCliente(compte.getCustomerId().toString()); // CU-570 : jamais en même temps que le profil
		situations.save(new SituationFiscale(compte.getCustomerId(), montant(avis.plafondEuros()), avis.anneePlafond(),
				avis.tmi(), dateMetier.maintenant().toOffsetDateTime(), AVIS_IMPOSITION, avis.methode()));
		return vue(compte.getCustomerId(), naissance(compte));
	}

	/** Contrôles communs (D) : plafond positif ou nul, année de l'avis en cours ou précédente, TMI de la liste. */
	private Map<String, String> erreurs(String plafondSaisi, Integer annee, Integer tmi) {
		int anneeEnCours = dateMetier.aujourdhui().getYear();
		Map<String, String> erreurs = new LinkedHashMap<>();
		if (montant(plafondSaisi) == null) {
			erreurs.put(CHAMP_PLAFOND, MESSAGE_PLAFOND);
		}
		if (annee == null || annee > anneeEnCours || annee < anneeEnCours - 1) {
			erreurs.put(CHAMP_ANNEE, MESSAGE_ANNEE);
		}
		if (tmi == null || !TMI.contains(tmi)) {
			erreurs.put(CHAMP_TMI, MESSAGE_TMI);
		}
		return erreurs;
	}

	/**
	 * Calcul pur (testé critère par critère) : situation en vigueur (ou null), parts déductibles déjà signées dans l'année
	 * de l'encaissement.
	 */
	static Estimation calculer(BigDecimal montant, LocalDate encaissement, LocalDate naissance, Situation situation,
			BigDecimal dejaDeductible) {
		BigDecimal verse = Arrondi.euros(montant);
		int annee = encaissement.getYear();
		if (naissance != null && !encaissement.isBefore(naissance.plusYears(AGE_SEUIL))) {
			return new Estimation(verse, encaissement, annee, zero(), verse, null, null, null, null, zero(),
					Motif.APRES_70_ANS, MESSAGE_70_ANS, INFORMATION);
		}
		if (situation != null && situation.plafondEuros() != null && situation.tmi() != null
				&& situation.anneePlafond() != null && situation.anneePlafond() > annee) {
			// PO 04/12/2026 : plafond d'une année future (questionnaire) : traité comme non saisi, message dédié.
			return new Estimation(verse, encaissement, annee, zero(), verse, null, null, situation.anneePlafond(), null,
					zero(), Motif.PLAFOND_ANNEE_FUTURE, messageAnneeFuture(situation.anneePlafond(), annee), INFORMATION);
		}
		if (situation == null || situation.plafondEuros() == null || situation.anneePlafond() == null
				|| situation.tmi() == null || situation.anneePlafond() < annee - 1) {
			return new Estimation(verse, encaissement, annee, zero(), verse, null, null, null, null, zero(),
					Motif.PLAFOND_NON_SAISI, MESSAGE_PLAFOND_NON_SAISI, INFORMATION);
		}
		BigDecimal restant = situation.plafondEuros().subtract(dejaDeductible).max(BigDecimal.ZERO);
		BigDecimal deductible = Arrondi.euros(verse.min(restant));
		BigDecimal economie = economie(deductible, situation.tmi());
		boolean anneePrecedente = situation.anneePlafond() == annee - 1;
		return new Estimation(verse, encaissement, annee, deductible, verse.subtract(deductible), situation.tmi(),
				Arrondi.euros(situation.plafondEuros()), situation.anneePlafond(), Arrondi.euros(restant), economie,
				anneePrecedente ? Motif.PLAFOND_ANNEE_PRECEDENTE : null,
				anneePrecedente ? messageAnneePrecedente(situation.anneePlafond()) : null, INFORMATION);
	}

	static String messageAnneeFuture(int anneePlafond, int anneeEncaissement) {
		return "Le plafond saisi concerne l'année " + anneePlafond
				+ ". Saisissez le plafond indiqué sur votre avis pour les versements de " + anneeEncaissement + ".";
	}

	static String messageAnneePrecedente(int anneePlafond) {
		return "Estimation calculée avec votre plafond " + anneePlafond
				+ ". Mettez-le à jour dès réception de votre nouvel avis d'imposition.";
	}

	/** Plafond saisi : chiffres, virgule ou point décimal, deux décimales au plus, espaces ignorés ; null sinon. */
	static BigDecimal montant(String saisi) {
		if (saisi == null) {
			return null;
		}
		String nettoye = saisi.replaceAll("[\\s\\u00A0\\u202F]", "").replace(',', '.');
		return MONTANT.matcher(nettoye).matches() ? Arrondi.euros(new BigDecimal(nettoye)) : null;
	}

	/** Situation en vigueur : dernière saisie, sinon dernier questionnaire validé (B) ; null si aucune. */
	Situation enVigueur(UUID cliente) {
		return saisies(cliente).stream().findFirst()
				.or(() -> profils.derniereVersion(cliente).map(Fiscalite::duQuestionnaire)).orElse(null);
	}

	/**
	 * CU-576 : saisies, avis et versions du questionnaire avec un plafond, du plus récent au plus ancien. Une version du
	 * questionnaire est cachée si la ligne voisine a les mêmes valeurs ; entre versions, la plus ancienne reste. Une saisie
	 * ou un avis n'est jamais caché.
	 */
	private List<Situation> historique(UUID cliente) {
		List<Situation> toutes = new ArrayList<>(saisies(cliente));
		profils.versionsDe(cliente).stream().map(Fiscalite::duQuestionnaire).filter(Objects::nonNull)
				.forEach(toutes::add);
		toutes.sort(Comparator.comparing(Situation::saisieLe).reversed());
		List<Situation> historique = new ArrayList<>();
		for (Situation ligne : toutes) {
			boolean repetee = !historique.isEmpty() && memesValeurs(historique.getLast(), ligne);
			if (repetee && QUESTIONNAIRE.equals(historique.getLast().origine())) {
				historique.removeLast();
			}
			else if (repetee && QUESTIONNAIRE.equals(ligne.origine())) {
				continue;
			}
			historique.add(ligne);
		}
		return historique;
	}

	/** Même année, même TMI et même plafond à l'euro inférieur (CU-570). */
	private static boolean memesValeurs(Situation a, Situation b) {
		return SituationDepuisProfil.eurosEntiers(a.plafondEuros()) == SituationDepuisProfil.eurosEntiers(b.plafondEuros())
				&& Objects.equals(a.anneePlafond(), b.anneePlafond()) && Objects.equals(a.tmi(), b.tmi());
	}

	/** Saisies et avis importés, du plus récent au plus ancien. */
	private List<Situation> saisies(UUID cliente) {
		return situations.findByCustomerIdOrderBySaisieLeDescIdDesc(cliente).stream()
				.map(s -> new Situation(s.getPlafondEuros(), s.getAnneePlafond(), s.getTmi(), s.getSaisieLe(),
						s.getOrigine(), s.getMethodeLecture(), s.getId()))
				.toList();
	}

	private static Situation duQuestionnaire(ProfilKyc profil) {
		Reponses r = profil.getReponses();
		if (r == null || r.plafondRetraiteEuros() == null) {
			return null;
		}
		return new Situation(Arrondi.euros(BigDecimal.valueOf(r.plafondRetraiteEuros())), r.plafondRetraiteAnnee(),
				r.tmi(), profil.getValideLe(), QUESTIONNAIRE, null, null);
	}

	private Estimation calculer(UUID cliente, LocalDate naissance, BigDecimal montant, LocalDate encaissement) {
		return calculer(montant, encaissement, naissance, enVigueur(cliente),
				deductiblesSignes(cliente, encaissement.getYear()));
	}

	/** Décision 1 : parts déductibles consommées dans l'année (après remboursement), tous les PER signés de la cliente. */
	private BigDecimal deductiblesSignes(UUID cliente, int annee) {
		return signes(cliente, annee).stream().map(VersementPer::getPartDeductible).reduce(BigDecimal.ZERO,
				BigDecimal::add);
	}

	private List<VersementPer> signes(UUID cliente, int annee) {
		return versements.findByCustomerIdAndAnneeAndStatutOrderByDateEncaissementAscIdAsc(cliente, annee,
				VersementPer.SIGNE);
	}

	private static List<VersementAnnee> affiches(List<VersementPer> signes) {
		return signes.stream()
				.map(v -> new VersementAnnee(v.getDateEncaissement(), v.getNumeroContrat(), v.getMontant(),
						v.getMontantRembourse(), v.getPartDeductible(), v.getPartNonDeductible()))
				.toList();
	}

	private static BigDecimal totalDeductible(List<VersementPer> signes) {
		return Arrondi.euros(signes.stream().map(VersementPer::getPartDeductible).reduce(BigDecimal.ZERO, BigDecimal::add));
	}

	/** Décision E : économie de l'année en cours, avec la TMI en vigueur. */
	private static BigDecimal economieEnVigueur(BigDecimal total, Situation enVigueur) {
		return enVigueur == null || enVigueur.tmi() == null ? zero() : economie(total, enVigueur.tmi());
	}

	static BigDecimal economie(BigDecimal deductible, int tmi) {
		return Arrondi.euros(deductible.multiply(BigDecimal.valueOf(tmi)), CENT);
	}

	private void enregistrer(VersementPer versement, Estimation estimation, String numeroContrat) {
		versement.calculer(estimation, numeroContrat, COMPARTIMENT_VOLONTAIRE,
				dateMetier.maintenant().toOffsetDateTime());
		versements.save(versement);
	}

	private Vue vue(UUID cliente, LocalDate naissance) {
		Situation enVigueur = enVigueur(cliente);
		LocalDate aujourdhui = dateMetier.aujourdhui();
		int annee = aujourdhui.getYear();
		List<VersementPer> signes = signes(cliente, annee);
		BigDecimal total = totalDeductible(signes);
		// Même règle que pour un versement du jour : 70 ans, plafond non saisi ou de l'année précédente.
		Estimation reference = calculer(BigDecimal.ZERO, aujourdhui, naissance, enVigueur, total);
		return new Vue(enVigueur, historique(cliente), annee, affiches(signes), total, reference.plafondRestant(),
				economieEnVigueur(total, enVigueur), reference.message(), INFORMATION,
				reference.motif() == Motif.APRES_70_ANS, annees(cliente, annee));
	}

	private static Estimation estimation(VersementPer v) {
		Motif motif = v.getMotif() == null ? null : Motif.valueOf(v.getMotif());
		String message = switch (motif) {
			case null -> null;
			case APRES_70_ANS -> MESSAGE_70_ANS;
			case PLAFOND_NON_SAISI -> MESSAGE_PLAFOND_NON_SAISI;
			case PLAFOND_ANNEE_PRECEDENTE -> messageAnneePrecedente(v.getAnneePlafond());
			case PLAFOND_ANNEE_FUTURE -> messageAnneeFuture(v.getAnneePlafond(), v.getAnnee());
		};
		return new Estimation(v.getMontant(), v.getDateEncaissement(), v.getAnnee(), v.getPartDeductible(),
				v.getPartNonDeductible(), v.getTmi() == null ? null : v.getTmi().intValue(), v.getPlafondEuros(),
				v.getAnneePlafond(), v.getPlafondRestant(), v.getEconomieEstimee(), motif, message, INFORMATION);
	}

	/** Même estimation que le récapitulatif : tout ce qui est affiché (parts, économie, TMI, année, motif). */
	private static boolean meme(VersementPer v, Estimation e) {
		return v.getMontant().compareTo(e.montant()) == 0 && v.getAnnee() == e.annee()
				&& v.getPartDeductible().compareTo(e.partDeductible()) == 0
				&& v.getPartNonDeductible().compareTo(e.partNonDeductible()) == 0
				&& v.getEconomieEstimee().compareTo(e.economieEstimee()) == 0
				&& Objects.equals(v.getTmi() == null ? null : v.getTmi().intValue(), e.tmi())
				&& Objects.equals(v.getAnneePlafond(), e.anneePlafond())
				&& Objects.equals(v.getMotif(), e.motif() == null ? null : e.motif().name());
	}

	private LocalDate naissance(Compte compte) {
		return dossiers.findById(compte.getDossierId()).map(Dossier::getDateNaissance)
				.orElseThrow(CompteInaccessibleException::new);
	}

	/** CU-545 : la page est ouverte (interrupteur) et la cliente connectée ; sinon refus (409, 401, 404). */
	@Transactional(readOnly = true)
	public void verifierAcces(String jetonSession) {
		exigerActive();
		comptes.compteCourant(jetonSession);
	}

	private void exigerActive() {
		if (!active()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

	private static BigDecimal zero() {
		return Arrondi.euros(BigDecimal.ZERO);
	}

}
