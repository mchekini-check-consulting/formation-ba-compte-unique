package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;
import com.example.compteunique.credit.AssuranceEmprunteur.Etat;
import com.example.compteunique.credit.AssuranceEmprunteur.Pret;
import com.example.compteunique.credit.AssuranceEmprunteur.TypeAssurance;
import com.example.compteunique.credit.CalculAssurance.Cout;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.credit.DocumentsImmobiliers.VueFichier;
import com.example.compteunique.credit.FicheAssurance.Fiche;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FinancementDossier.Calcul;
import com.example.compteunique.credit.PlanFinancement.Contenu;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.messagerie.Messagerie;

/**
 * CU-606 : assurance du prêt immobilier, ouverte quand un plan est validé. Le serveur décide seul si la demande part chez
 * l'assureur et recalcule tous les montants. Une demande est enregistrée avec son numéro avant l'appel : une réponse ne
 * s'applique qu'à la demande en cours qui porte ce numéro. Aucune donnée de santé, et aucune réponse dans les journaux.
 */
@Service
@Loggable
public class AssurancesEmprunteur {

	static final String PLAN_D_ABORD = "Validez d'abord votre plan de financement.";
	static final String CONFIRMATION_A_REFAIRE = "Votre projet ou votre situation a changé : votre confirmation est à refaire. "
			+ "Votre assurance reste visible, mais vous ne pouvez pas la changer pour le moment.";
	static final String PLAN_A_REVALIDER = "Votre plan de financement est à valider de nouveau. Votre assurance reste visible, "
			+ "mais vous ne pouvez pas la changer pour le moment.";
	static final String FICHE = "Ouvrez d'abord la fiche d'information sur l'assurance.";
	static final String EFFACER_CONTRAT = "Votre contrat déposé sera effacé. Continuer ?";
	static final String PLUS_EN_COURS = "Ce choix n'est plus celui en cours. Vérifiez votre assurance.";
	static final String PAS_ACCEPTEE = "Votre assurance doit être acceptée avant de la confirmer.";
	static final String A_REVOIR = "Votre assurance est à revoir : elle ne correspond plus à votre prêt ou à votre situation.";
	static final String AFFICHAGE_DEPASSE = "Les montants ont changé pendant votre visite. Vérifiez-les avant de confirmer.";
	static final String PART = "Indiquez une part de 0 à 100 %, sans virgule";
	static final String NOM = "Indiquez le nom de l'assureur";
	static final String NOM_LONG = "Indiquez 100 caractères au plus";
	static final String COUT = "Indiquez un coût en euros, supérieur à 0 €";
	static final String HUIT_ANS_TROP_ELEVE = "Le coût sur 8 ans ne peut pas dépasser le coût total";
	static final String CONTRAT = "Déposez votre contrat ou votre devis";
	static final String OBJET = "Une réponse est disponible dans votre espace";
	static final String TEXTE = "Bonjour,\n\nUne réponse est disponible dans votre espace. Connectez-vous pour la voir.";

	private static final int NOM_MAX = 100;

	private final DossiersImmobiliers dossiers;
	private final Stockage stockage;
	private final FinancementDossier financement;
	private final SituationsDeclarees situations;
	private final DocumentsImmobiliers documents;
	private final FicheAssurance ficheAssurance;
	private final Assureur assureur;
	private final Messagerie messagerie;
	private final DateMetier dateMetier;
	private final TransactionTemplate transaction;

	public AssurancesEmprunteur(DossiersImmobiliers dossiers, Stockage stockage, FinancementDossier financement,
			SituationsDeclarees situations, DocumentsImmobiliers documents, FicheAssurance ficheAssurance,
			ObjectProvider<Assureur> assureur, Messagerie messagerie, DateMetier dateMetier, TransactionTemplate transaction) {
		this.dossiers = dossiers;
		this.stockage = stockage;
		this.financement = financement;
		this.situations = situations;
		this.documents = documents;
		this.ficheAssurance = ficheAssurance;
		this.assureur = assureur.getIfAvailable(() -> (cliente, numero) -> new Reponse(Decision.INDISPONIBLE, null));
		this.messagerie = messagerie;
		this.dateMetier = dateMetier;
		this.transaction = transaction;
	}

	@Component("stockageAssurances")
	record Stockage(DossierImmobilierRepository dossiers, AssuranceEmprunteurRepository assurances,
			PlanFinancementRepository plans, DossierRepository ouvertures) {
	}

	/** parts : part assurée, en %, par prêt immobilier en cours. effacerContrat : la cliente a répondu à la question. */
	public record ChoixBanque(Long version, Map<Long, BigDecimal> parts, Boolean effacerContrat) {
	}

	public record ChoixAutre(Long version, String nom, BigDecimal coutTotal, BigDecimal coutHuitAns, Boolean effacerContrat) {
	}

	/** Montants affichés à la cliente : elle ne confirme jamais des montants recalculés sans les avoir vus. */
	public record ConfirmationAssurance(Long version, Long numero, BigDecimal mensualite, BigDecimal coutTotal,
			BigDecimal taegPct, Boolean effacerContrat) {
	}

	/** part : vide si elle n'est pas encore indiquée. */
	public record PretEnCours(Long id, BigDecimal capitalRestant, String banque, Integer part) {
	}

	/** tauxAnnuelPct : vide si le prêt a changé depuis. */
	public record VueCout(BigDecimal mensuel, BigDecimal huitAns, BigDecimal total, BigDecimal tauxAnnuelPct) {
	}

	/**
	 * aRevoir : raisons, vide si le choix correspond au prêt. plan : montants à confirmer, vide si rien n'est à confirmer.
	 * contratEfface : remplacer ce choix efface son contrat.
	 */
	public record VueChoix(Long numero, TypeAssurance type, String nomAssureur, Etat etat, boolean sansQuestionnaire,
			VueCout cout, List<String> aRevoir, Contenu plan, String messageUsure, VueFichier contrat, boolean contratEfface,
			List<GarantieAssurance> garantiesManquantes, String texteRefus, OffsetDateTime demandeLe, OffsetDateTime reponseLe,
			OffsetDateTime confirmeLe) {
	}

	/** lecture : raison si rien ne peut être changé. banque : coût au tarif du jour, vide sans taux du jour. */
	public record VueAssurance(String lecture, OffsetDateTime ficheLe, List<GarantieAssurance> garanties, VueCout banque,
			List<PretEnCours> pretsEnCours, VueChoix enCours, VueChoix confirmee) {
	}

	public record EnsembleAssurance(DossiersImmobiliers.Vue dossier, VueAssurance assurance) {
	}

	public EnsembleAssurance consulter(String jetonSession, long id) {
		Compte compte = dossiers.compte(jetonSession);
		return transaction.execute(t -> ensemble(ouverte(dossiers.lire(compte, id)), compte));
	}

	/** La date de la première ouverture est gardée. */
	@LogMetier(message = "fiche d'information sur l'assurance ouverte", messageEchec = "ouverture de la fiche d'information refusée")
	public Fiche ouvrirLaFiche(String jetonSession, long id) {
		Compte compte = dossiers.compteActif(jetonSession);
		transaction.executeWithoutResult(t -> {
			ouverte(dossiers.lire(compte, id));
			stockage.dossiers().verrouiller(id, compte.getCustomerId()).ifPresent(d -> d.ouvrirLaFiche(maintenant()));
		});
		return ficheAssurance.lire();
	}

	/** Sans question de santé si les deux conditions sont remplies ; sinon la demande part chez l'assureur, une seule fois. */
	@LogMetier(message = "choix de l'assurance de la banque enregistré", messageEchec = "choix de l'assurance refusé")
	public EnsembleAssurance choisirLaBanque(String jetonSession, long id, ChoixBanque choix) {
		Compte compte = dossiers.compteActif(jetonSession);
		Long numero = transaction.execute(t -> demander(compte, id, choix));
		if (numero != null) {
			appliquer(compte, numero, interroger(compte, numero), false);
		}
		return consulter(jetonSession, id);
	}

	/** Numéro de la demande à envoyer à l'assureur ; vide si rien n'est à envoyer. */
	private Long demander(Compte compte, long id, ChoixBanque choix) {
		DossierImmobilier d = modifiable(compte, id, choix.version());
		if (d.getBien().dateLimite() != null && d.getBien().dateLimite().isBefore(dateMetier.aujourdhui())) {
			throw refus(DossiersImmobiliers.DELAI_PASSE);
		}
		d.assurer(parts(d, choix.parts()));
		BigDecimal montant = dossiers.montant(d);
		Calcul calcul = financement.calculer(d, montant);
		Choisies avant = choisies(d);
		d.modifierLePlan(maintenant());
		if (avant.confirmee() != null && avant.confirmee().estDeLaBanque() && aRevoir(avant.confirmee(), d, compte, calcul).isEmpty()) {
			// Elle garde l'assurance déjà confirmée, valable avec les parts indiquées.
			effacer(avant.enCours(), avant.confirmee(), null, choix.effacerContrat());
			return null;
		}
		Pret pret = pret(d, calcul);
		boolean sansQuestion = financement.sansQuestionDeSante(d, compte, pret);
		AssuranceEmprunteur enCours = avant.enCours();
		if (enCours != null && enCours.getEtat() == Etat.A_ENVOYER && !sansQuestion && aRevoir(enCours, d, compte, calcul).isEmpty()) {
			return enCours.getId();
		}
		effacer(enCours, avant.confirmee(), null, choix.effacerContrat());
		AssuranceEmprunteur nouvelle = stockage.assurances().save(AssuranceEmprunteur.banque(id, pret,
				calcul.prets().tarifAssuranceBanque(), sansQuestion, maintenant()));
		return sansQuestion ? null : nouvelle.getId();
	}

	/** Une panne ou une réponse sans prix est « indisponible » : la demande reste à envoyer. */
	private Reponse interroger(Compte compte, long numero) {
		try {
			return assureur.demander(compte.getCustomerId(), numero);
		} catch (RuntimeException panne) {
			return new Reponse(Decision.INDISPONIBLE, null);
		}
	}

	/** Réponse arrivée après la demande : la cliente est prévenue par un e-mail qui n'en dit rien. */
	@LogMetier(message = "réponse sur l'assurance reçue", messageEchec = "réponse sur l'assurance non enregistrée")
	public void recevoir(Compte compte, long numero, Reponse reponse) {
		if (!appliquer(compte, numero, reponse, true)) {
			throw refus(PLUS_EN_COURS);
		}
	}

	/** Faux si la demande n'est plus celle en cours : elle a été remplacée ou a déjà sa réponse. */
	private boolean appliquer(Compte compte, long numero, Reponse r, boolean prevenir) {
		boolean prix = r.nouveauTarifPct() != null && r.nouveauTarifPct().signum() > 0;
		return Boolean.TRUE.equals(transaction.execute(t -> {
			AssuranceEmprunteur a = verrouiller(compte, numero);
			if (a == null || a.getEtat() != Etat.A_ENVOYER && a.getEtat() != Etat.EN_ATTENTE) {
				return false;
			}
			if (r.decision() == Decision.EN_ATTENTE) {
				a.attendre();
			} else if (r.decision() != Decision.INDISPONIBLE && (r.decision() != Decision.AVEC_CONDITIONS || prix)) {
				a.repondre(Etat.valueOf(r.decision().name()), r.nouveauTarifPct(), maintenant());
				if (prevenir) {
					prevenir(compte);
				}
			}
			return true;
		}));
	}

	/** Contrat d'un autre assureur étudié par la banque ; sans garantie manquante, il est accepté. */
	@LogMetier(message = "étude d'un contrat d'assurance enregistrée", messageEchec = "étude d'un contrat d'assurance refusée")
	public void etudier(Compte compte, long numero, Set<GarantieAssurance> manquantes, String texte) {
		transaction.executeWithoutResult(t -> {
			AssuranceEmprunteur a = verrouiller(compte, numero);
			if (a == null || a.getEtat() != Etat.EN_ETUDE) {
				throw refus(PLUS_EN_COURS);
			}
			if (manquantes.isEmpty()) {
				a.repondre(Etat.ACCEPTEE, null, maintenant());
			} else {
				a.refuserLeContrat(manquantes, texte, maintenant());
			}
			prevenir(compte);
		});
	}

	/** Le dossier est verrouillé avant de lire la demande : un changement de choix au même moment attend, ou passe avant. */
	private AssuranceEmprunteur verrouiller(Compte compte, long numero) {
		return stockage.assurances().dossierDeLaDemande(numero)
				.flatMap(id -> stockage.dossiers().verrouiller(id, compte.getCustomerId()))
				.flatMap(d -> stockage.assurances().findById(numero)).orElse(null);
	}

	private void prevenir(Compte compte) {
		stockage.ouvertures().findById(compte.getDossierId()).map(Dossier::getEmail)
				.ifPresent(email -> messagerie.envoyerEmail(email, OBJET, TEXTE));
	}

	/** Le fichier est contrôlé avant la transaction qui l'enregistre. Sans fichier, le dernier contrat déposé est renvoyé. */
	@LogMetier(message = "contrat d'un autre assureur envoyé", messageEchec = "envoi d'un contrat d'assurance refusé")
	public EnsembleAssurance choisirUnAutreAssureur(String jetonSession, long id, ChoixAutre choix, List<MultipartFile> envoi) {
		Compte compte = dossiers.compteActif(jetonSession);
		boolean nouveau = envoi != null && !envoi.isEmpty();
		if (!nouveau) {
			return transaction.execute(t -> etudier(compte, id, choix, null, 0));
		}
		return documents.suivreContrat(id, () -> {
			long reference = transaction.execute(t -> {
				controler(modifiable(compte, id, choix.version()), choix, true);
				return documents.prochainContrat(id);
			});
			Chiffre chiffre = documents.preparerContrat(compte, id, reference, envoi);
			return transaction.execute(t -> etudier(compte, id, choix, chiffre, reference));
		});
	}

	private EnsembleAssurance etudier(Compte compte, long id, ChoixAutre choix, Chiffre chiffre, long reference) {
		DossierImmobilier d = modifiable(compte, id, choix.version());
		Choisies avant = choisies(d);
		controler(d, choix, chiffre != null);
		Pret pret = pret(d, financement.calculer(d, dossiers.montant(d)));
		Long garde = chiffre == null ? avant.contrat() : null;
		effacer(avant.enCours(), avant.confirmee(), garde, choix.effacerContrat());
		Long document = chiffre == null ? garde : documents.enregistrerContrat(d, reference, chiffre);
		stockage.assurances().save(AssuranceEmprunteur.autre(id, pret, choix.nom().strip(),
				CalculAssurance.autre(choix.coutTotal(), choix.coutHuitAns(), pret.mois()), document, maintenant()));
		d.modifierLePlan(maintenant());
		return ensemble(d, compte);
	}

	private void controler(DossierImmobilier d, ChoixAutre choix, boolean nouveau) {
		Map<String, String> champs = new LinkedHashMap<>();
		String nom = choix.nom() == null ? "" : choix.nom().strip();
		SimulateurImmobilier.exiger(champs, "nom", !nom.isEmpty(), NOM);
		SimulateurImmobilier.exiger(champs, "nom", nom.length() <= NOM_MAX, NOM_LONG);
		boolean total = controlerCout(champs, "coutTotal", choix.coutTotal());
		boolean huitAns = controlerCout(champs, "coutHuitAns", choix.coutHuitAns());
		SimulateurImmobilier.exiger(champs, "coutHuitAns", !total || !huitAns
				|| choix.coutHuitAns().compareTo(choix.coutTotal()) <= 0, HUIT_ANS_TROP_ELEVE);
		SimulateurImmobilier.exiger(champs, "fichier", nouveau || choisies(d).contrat() != null, CONTRAT);
		DossiersImmobiliers.refuserSi(champs);
	}

	private static boolean controlerCout(Map<String, String> champs, String champ, BigDecimal montant) {
		SimulateurImmobilier.exiger(champs, champ, montant != null && montant.signum() > 0, COUT);
		SimulateurImmobilier.exiger(champs, champ, SimulateurImmobilier.valide(montant), SimulateurImmobilier.MONTANT);
		return !champs.containsKey(champ);
	}

	/** Le plan garde sa date de validation, avec les montants de l'assurance confirmée. */
	@LogMetier(message = "assurance confirmée", messageEchec = "confirmation de l'assurance refusée")
	public EnsembleAssurance confirmer(String jetonSession, long id, ConfirmationAssurance affiche) {
		Compte compte = dossiers.compteActif(jetonSession);
		return transaction.execute(t -> {
			DossierImmobilier d = modifiable(compte, id, affiche.version());
			Choisies avant = choisies(d);
			AssuranceEmprunteur a = avant.enCours();
			if (a == null || !a.getId().equals(affiche.numero())) {
				throw refus(PLUS_EN_COURS);
			}
			if (!a.estAcceptee()) {
				throw refus(PAS_ACCEPTEE);
			}
			Calcul calcul = financement.calculer(d, dossiers.montant(d));
			if (!aRevoir(a, d, compte, calcul).isEmpty()) {
				throw refus(A_REVOIR);
			}
			Contenu plan = calcul.avec(d, a);
			if (!plan.memesMontants(affiche.mensualite(), affiche.coutTotal(), affiche.taegPct())) {
				throw refus(AFFICHAGE_DEPASSE);
			}
			OffsetDateTime valideLe = financement.valide(d).orElseThrow().getValideLe();
			effacer(avant.confirmee(), a, null, affiche.effacerContrat());
			a.confirmer(maintenant());
			stockage.assurances().saveAndFlush(a);
			stockage.plans().save(new PlanFinancement(id, plan, valideLe));
			d.modifierLePlan(maintenant());
			return ensemble(d, compte);
		});
	}

	private record Choisies(AssuranceEmprunteur enCours, AssuranceEmprunteur confirmee) {

		/** Dernier contrat déposé, à garder pour un nouvel envoi avec le même fichier. */
		Long contrat() {
			Long dernier = enCours == null ? null : enCours.getDocumentId();
			return dernier != null || confirmee == null ? dernier : confirmee.getDocumentId();
		}

	}

	private Choisies choisies(DossierImmobilier d) {
		List<AssuranceEmprunteur> toutes = stockage.assurances().findByDossierIdOrderById(d.getId());
		return new Choisies(toutes.stream().filter(a -> !a.estConfirmee()).findFirst().orElse(null),
				toutes.stream().filter(AssuranceEmprunteur::estConfirmee).findFirst().orElse(null));
	}

	/** Un choix remplacé est effacé avec son contrat, sauf si l'autre choix ou le nouvel envoi garde ce fichier. */
	private void effacer(AssuranceEmprunteur remplacee, AssuranceEmprunteur autre, Long garde, Boolean accord) {
		if (remplacee == null) {
			return;
		}
		boolean contrat = contratEfface(remplacee, autre) && !remplacee.getDocumentId().equals(garde);
		if (contrat && !Boolean.TRUE.equals(accord)) {
			throw refus(EFFACER_CONTRAT);
		}
		stockage.assurances().effacer(remplacee.getId());
		if (contrat) {
			documents.effacerContrat(remplacee.getDossierId(), remplacee.getDocumentId());
		}
	}

	private static boolean contratEfface(AssuranceEmprunteur a, AssuranceEmprunteur autre) {
		return a.getDocumentId() != null && (autre == null || !a.getDocumentId().equals(autre.getDocumentId()));
	}

	/** Une réponse par prêt immobilier en cours ; les autres clés sont ignorées. */
	private Map<Long, Integer> parts(DossierImmobilier d, Map<Long, BigDecimal> recues) {
		Map<Long, BigDecimal> saisies = recues == null ? Map.of() : recues;
		Map<String, String> champs = new LinkedHashMap<>();
		Map<Long, Integer> parts = new LinkedHashMap<>();
		for (CreditDeclare credit : situations.pretsImmobiliersGardes(d)) {
			BigDecimal part = saisies.get(credit.getId());
			boolean valide = part != null && part.stripTrailingZeros().scale() <= 0 && part.signum() >= 0
					&& part.compareTo(BigDecimal.valueOf(100)) <= 0;
			SimulateurImmobilier.exiger(champs, "part-" + credit.getId(), valide, PART);
			if (valide) {
				parts.put(credit.getId(), part.intValueExact());
			}
		}
		DossiersImmobiliers.refuserSi(champs);
		return parts;
	}

	private static Pret pret(DossierImmobilier d, Calcul calcul) {
		Contenu plan = calcul.contenu();
		return new Pret(plan.montant(), plan.dureeAns(), plan.decalageMois(), plan.usage(), d.getBien().dateLimite());
	}

	/** Un refus n'est pas à revoir : il est à remplacer. */
	private List<String> aRevoir(AssuranceEmprunteur a, DossierImmobilier d, Compte compte, Calcul calcul) {
		return a.getEtat() == Etat.REFUSEE ? List.of()
				: financement.assuranceARevoir(a, d, compte, dossiers.montant(d), calcul);
	}

	private DossierImmobilier ouverte(DossierImmobilier d) {
		if (financement.valide(d).isEmpty()) {
			throw refus(PLAN_D_ABORD);
		}
		return d;
	}

	/** La fiche est ouverte avant de choisir, donc aussi avant de confirmer. */
	private DossierImmobilier modifiable(Compte compte, long id, Long version) {
		DossierImmobilier d = ouverte(dossiers.modifiable(compte, id, version));
		String lecture = lecture(d, compte, financement.calculer(d, dossiers.montant(d)));
		if (lecture != null) {
			throw refus(lecture);
		}
		if (d.getFicheAssuranceLe() == null) {
			throw refus(FICHE);
		}
		return d;
	}

	private String lecture(DossierImmobilier d, Compte compte, Calcul calcul) {
		if (!compte.isActif()) {
			return DossiersImmobiliers.COMPTE_REQUIS;
		}
		if (!d.estConfirme(situations.version(d.getCustomerId()))) {
			return CONFIRMATION_A_REFAIRE;
		}
		if (calcul.contenu() == null) {
			return calcul.indisponible();
		}
		Contenu valide = financement.valide(d).orElseThrow().getContenu();
		return FinancementDossier.planARevalider(d, calcul, valide).isEmpty() ? null : PLAN_A_REVALIDER;
	}

	private EnsembleAssurance ensemble(DossierImmobilier d, Compte compte) {
		Calcul calcul = financement.calculer(d, dossiers.montant(d));
		Contenu plan = calcul.contenu();
		Choisies choix = choisies(d);
		String lecture = lecture(d, compte, calcul);
		VueCout banque = plan == null ? null : vue(CalculAssurance.banque(plan.montant(), plan.mois(),
				calcul.prets().tarifAssuranceBanque()), plan);
		List<PretEnCours> prets = situations.pretsImmobiliersGardes(d).stream().map(c -> new PretEnCours(c.getId(),
				c.getContenu().capitalRestant(), c.getContenu().banque(), d.getPartsAssurees().get(c.getId()))).toList();
		return new EnsembleAssurance(dossiers.vue(d, compte), new VueAssurance(lecture,
				heure(d.getFicheAssuranceLe()), CalculAssurance.exigees(d.getBien().usage()), banque, prets,
				vue(choix.enCours(), choix.confirmee(), d, compte, calcul), vue(choix.confirmee(), choix.enCours(), d, compte, calcul)));
	}

	private VueChoix vue(AssuranceEmprunteur a, AssuranceEmprunteur autre, DossierImmobilier d, Compte compte, Calcul calcul) {
		if (a == null) {
			return null;
		}
		List<String> aRevoir = aRevoir(a, d, compte, calcul);
		Contenu plan = calcul.contenu();
		boolean memePret = plan != null && a.getPret().memesMontants(plan.montant(), plan.dureeAns(), plan.decalageMois());
		Contenu aConfirmer = memePret && !a.estConfirmee() && a.estAcceptee() && aRevoir.isEmpty() ? calcul.avec(d, a) : null;
		return new VueChoix(a.getId(), a.getType(), a.getNomAssureur(), a.getEtat(), a.isSansQuestionnaire(),
				vue(a.getCout(), memePret ? plan : null), aRevoir, aConfirmer, PlansFinancement.messageUsure(aConfirmer),
				a.getDocumentId() == null ? null : documents.contrat(a.getDossierId(), a.getDocumentId()), contratEfface(a, autre),
				a.getGarantiesManquantes().stream().sorted().toList(), a.getTexteRefus(), heure(a.getDemandeLe()),
				heure(a.getReponseLe()), heure(a.getConfirmeLe()));
	}

	private static VueCout vue(Cout c, Contenu plan) {
		return new VueCout(c.mensuel(), c.huitAns(), c.total(), plan == null ? null : plan.tauxAnnuel(c.mensuel()));
	}

	private static OffsetDateTime heure(OffsetDateTime quand) {
		return quand == null ? null : DateMetier.heureDeParis(quand);
	}

	private static DemandeRefusee refus(String message) {
		return new DemandeRefusee(HttpStatus.CONFLICT, message);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
