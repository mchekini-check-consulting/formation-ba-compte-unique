package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.BanqueCliente.CompteBanque;
import com.example.compteunique.credit.BanqueCliente.CreditBanque;
import com.example.compteunique.credit.CalculSituation.Calcul;
import com.example.compteunique.credit.CreditDeclare.TypeCredit;
import com.example.compteunique.credit.DossierImmobilier.Etape;
import com.example.compteunique.credit.EpargneDeclaree.TypeEpargne;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.credit.SituationDeclaree.Contrat;
import com.example.compteunique.credit.SituationDeclaree.RevenuAnnuel;
import com.example.compteunique.credit.SituationDeclaree.Salaire;
import com.example.compteunique.credit.SituationDeclaree.TypeRevenu;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.patrimoine.TypeProduit;

/**
 * CU-602 : situation détaillée de la cliente, commune à ses dossiers, et taux d'effort du projet. Crédit soldé et épargne
 * utilisée sont enregistrés par dossier. L'accès (session, interrupteur, compte, version du dossier) est contrôlé par
 * {@link DossiersImmobiliers}, seul appelant, dans sa transaction. La déclaration du crédit à la consommation est
 * seulement lue, en rappel.
 */
@Service
@Loggable
public class SituationsDeclarees {

	/** Provisoire (PO, 24/12/2026) : premier remboursement estimé 4 mois après aujourd'hui. */
	static final int PREMIER_REMBOURSEMENT_MOIS = 4;
	static final int LIGNES_MAX = 30;
	static final String VERSION_DEPASSEE = "Votre situation a été modifiée ailleurs, par exemple dans un autre onglet. Votre "
			+ "saisie n'a pas été enregistrée : affichez la dernière version avant de continuer.";
	static final String MONTANT_POSITIF = "Indiquez un montant supérieur à 0 €";
	static final String DATE = "Indiquez cette date";
	static final String DATE_FUTURE = "Cette date est dans le futur : indiquez une date jusqu'à aujourd'hui";
	static final String CREDIT_TERMINE = "Cette date est passée : retirez ce crédit s'il est terminé";
	static final String AJOUTER_CREDITS = "Ajoutez vos crédits, ou cochez « Je n'ai aucun crédit »";
	static final String CREDITS_OU_AUCUN = "Retirez vos crédits, ou décochez « Je n'ai aucun crédit »";
	static final String TROP_LONG = "Indiquez 100 caractères au plus";
	static final String TROP_DE_LIGNES = "Indiquez 30 lignes au plus";
	static final String UTILISE = "Le montant utilisé ne peut pas dépasser le montant de cette épargne";
	static final String SOLDE = "Le montant utilisé ne peut pas dépasser le solde du compte";
	static final String COMPTE = "Ce compte n'est pas disponible";
	static final String PER = "Un PER peut être utilisé seulement pour votre résidence principale";
	static final String ADULTES = "Indiquez au moins 1 adulte";
	static final String ENFANTS = "Indiquez un nombre d'enfants, 0 si vous n'en avez pas";
	static final String CREDITS_NON_LUS = "Nous n'avons pas pu lire les crédits signés chez nous. Vous pouvez continuer : le taux "
			+ "d'effort affiché n'en tient pas compte.";
	static final String COMPTES_NON_LUS = "Nous n'avons pas pu lire tous vos comptes chez nous. Vous pouvez continuer et "
			+ "revenir plus tard à cette étape.";

	private static final String CHAMP_CREDITS = "credits";
	private static final int PERSONNES_MAX = 20;
	private static final int BANQUE_MAX = 100;
	private static final List<TypeBareme> PART_LOYERS = List.of(TypeBareme.LOYERS_RECUS_COMPTES);

	private final SituationDeclareeRepository situations;
	private final CreditDeclareRepository credits;
	private final EpargneDeclareeRepository epargnes;
	private final SituationFinanciereRepository declarationsConso;
	private final Baremes baremes;
	private final DateMetier dateMetier;
	private final BigDecimal seuilPct;

	public SituationsDeclarees(SituationDeclareeRepository situations, CreditDeclareRepository credits,
			EpargneDeclareeRepository epargnes, SituationFinanciereRepository declarationsConso, Baremes baremes,
			DateMetier dateMetier, @Value("${app.credit.seuil-endettement}") BigDecimal seuilPct) {
		this.situations = situations;
		this.credits = credits;
		this.epargnes = epargnes;
		this.declarationsConso = declarationsConso;
		this.baremes = baremes;
		this.dateMetier = dateMetier;
		this.seuilPct = seuilPct;
	}

	/** version : celle du dossier ; versionSituation : celle de la situation, 0 si rien n'est encore déclaré. */
	public record SaisieRevenus(Long version, Long versionSituation, List<Salaire> salaires,
			Map<Integer, BigDecimal> primes, Map<Integer, BigDecimal> independant, BigDecimal pensionsRecues,
			BigDecimal loyersRecus) {
	}

	/** id : vide pour un nouveau crédit ; solde : « Ce crédit sera soldé avec ce projet ». */
	public record SaisieCredit(Long id, TypeCredit type, BigDecimal mensualite, BigDecimal capitalRestant, LocalDate dateFin,
			String banque, Boolean solde) {

		CreditDeclare.Contenu contenu() {
			return new CreditDeclare.Contenu(type, centimes(mensualite), centimes(capitalRestant), dateFin,
					banque == null || banque.isBlank() ? null : banque.strip());
		}

	}

	public record SaisieCharges(Long version, Long versionSituation, Boolean aucunCredit, List<SaisieCredit> credits,
			BigDecimal loyerActuel, BigDecimal pensionVersee) {
	}

	/** utilise : montant utilisé pour ce projet, vide ou 0 si rien. */
	public record SaisieEpargne(Long id, TypeEpargne type, BigDecimal montant, BigDecimal utilise) {
	}

	public record CompteUtilise(String cle, BigDecimal utilise) {
	}

	public record SaisieEpargnes(Long version, Long versionSituation, List<SaisieEpargne> epargnes,
			List<CompteUtilise> comptes, Integer adultes, Integer enfants) {
	}

	/** le : vide si la partie n'est pas encore déclarée ; aVerifier : déclarée il y a 12 mois ou plus. */
	public record Declaration(OffsetDateTime le, boolean aVerifier) {
	}

	public record VueRevenus(Declaration declaration, List<Salaire> salaires, Map<Integer, BigDecimal> primes,
			Map<Integer, BigDecimal> independant, BigDecimal pensionsRecues, BigDecimal loyersRecus) {
	}

	/** solde : vide si la question n'a pas encore de réponse pour ce projet (le crédit est compté). */
	public record VueCredit(Long id, TypeCredit type, BigDecimal mensualite, BigDecimal capitalRestant, LocalDate dateFin,
			String banque, Boolean solde, boolean finitAvant) {
	}

	public record VueCharges(Declaration declaration, Boolean aucunCredit, List<VueCredit> credits, BigDecimal loyerActuel,
			boolean loyerCompte, BigDecimal pensionVersee) {
	}

	public record VueCompte(String cle, TypeProduit type, String reference, BigDecimal solde, BigDecimal utilise) {
	}

	public record VueEpargne(Declaration declaration, List<SaisieEpargne> epargnes, List<VueCompte> comptes,
			boolean perPropose, Integer adultes, Integer enfants) {
	}

	/** Les 3 totaux du crédit à la consommation, montrés tant que les revenus détaillés ne sont pas déclarés. */
	public record RappelConso(BigDecimal revenusNets, BigDecimal loyerOuCreditImmobilier, BigDecimal creditsEnCours,
			OffsetDateTime declareeLe) {
	}

	/** annee : année en cours ; aCalculer : raison si le taux d'effort n'est pas calculé. */
	public record VueSituation(long version, int annee, VueRevenus revenus, VueCharges charges, VueEpargne epargne,
			List<CreditBanque> creditsBanque, String messageCredits, String messageComptes, LocalDate premierRemboursement,
			Calcul calcul, BigDecimal seuilPct, String messageEffort, String aCalculer, RappelConso rappelConso) {
	}

	/** Étape 4. */
	void declarerRevenus(DossierImmobilier dossier, SaisieRevenus s) {
		SituationDeclaree situation = verrouiller(dossier.getCustomerId(), s.versionSituation());
		List<Salaire> salaires = liste(s.salaires());
		Map<String, String> champs = new LinkedHashMap<>();
		SimulateurImmobilier.exiger(champs, "salaires", salaires.size() <= LIGNES_MAX, TROP_DE_LIGNES);
		for (int i = 0; i < salaires.size(); i++) {
			Salaire salaire = salaires.get(i);
			String ligne = "salaires-" + i + "-";
			positif(champs, ligne + "montant", salaire.montant());
			SimulateurImmobilier.exiger(champs, ligne + "contrat", salaire.contrat() != null, SimulateurImmobilier.CHOIX);
			SimulateurImmobilier.exiger(champs, ligne + "debut", salaire.debut() != null, DATE);
			SimulateurImmobilier.exiger(champs, ligne + "debut",
					salaire.debut() == null || !salaire.debut().isAfter(dateMetier.aujourdhui()), DATE_FUTURE);
		}
		Set<RevenuAnnuel> annuels = new HashSet<>();
		annuels.addAll(annees(champs, "primes", TypeRevenu.PRIME, s.primes(), CalculSituation.ANNEES_PRIMES));
		annuels.addAll(annees(champs, "independant", TypeRevenu.INDEPENDANT, s.independant(),
				CalculSituation.ANNEES_INDEPENDANT));
		montant(champs, "pensionsRecues", s.pensionsRecues());
		montant(champs, "loyersRecus", s.loyersRecus());
		refuserSi(champs);

		List<Object> avant = contenuRevenus(situation);
		situation.declarerRevenus(numeroter(salaires, situation.getSalaires()), annuels,
				centimes(s.pensionsRecues()), centimes(s.loyersRecus()), maintenant());
		versionSi(situation, !avant.equals(contenuRevenus(situation)));
	}

	/** Étape 5. Les crédits sont communs à tous les dossiers ; « soldé avec ce projet » reste dans celui-ci. */
	void declarerCharges(DossierImmobilier dossier, SaisieCharges s) {
		SituationDeclaree situation = verrouiller(dossier.getCustomerId(), s.versionSituation());
		List<SaisieCredit> saisis = liste(s.credits());
		refuserSi(controlerCharges(s, saisis));

		Map<Long, CreditDeclare> connus = parId(credits.findByCustomerIdOrderById(dossier.getCustomerId()), CreditDeclare::getId);
		Map<Long, CreditDeclare> retires = new HashMap<>(connus);
		Map<Long, Boolean> soldes = new HashMap<>();
		boolean change = !Arrays.asList(situation.getAucunCredit(), situation.getLoyerActuel(), situation.getPensionVersee())
				.equals(Arrays.asList(aucun(s), centimes(s.loyerActuel()), centimes(s.pensionVersee())));
		for (SaisieCredit saisi : saisis) {
			CreditDeclare credit;
			if (saisi.id() == null) {
				credit = credits.save(new CreditDeclare(dossier.getCustomerId(), saisi.contenu()));
				change = true;
			} else {
				credit = connu(retires.remove(saisi.id()));
				change |= !credit.getContenu().equals(saisi.contenu());
				credit.modifier(saisi.contenu());
			}
			soldes.put(credit.getId(), saisi.solde());
		}
		dossier.repondreCredits(soldes);
		credits.deleteAll(retires.values());
		situation.declarerCharges(aucun(s), centimes(s.loyerActuel()), centimes(s.pensionVersee()), maintenant());
		versionSi(situation, change || !retires.isEmpty());
	}

	/** Étape 6. L'épargne déclarée est commune ; le montant utilisé reste dans ce dossier. Aucun mouvement d'argent. */
	void declarerEpargne(DossierImmobilier dossier, SaisieEpargnes s, Banque banque) {
		SituationDeclaree situation = verrouiller(dossier.getCustomerId(), s.versionSituation());
		boolean perPropose = perPropose(dossier);
		List<SaisieEpargne> saisies = liste(s.epargnes());
		Map<String, CompteBanque> comptes = banque.comptes().stream()
				.collect(Collectors.toMap(CompteBanque::cle, Function.identity()));
		List<CompteUtilise> utilises = liste(s.comptes()).stream().filter(c -> c.utilise() != null && c.utilise().signum() != 0)
				.toList();
		refuserSi(controlerEpargne(s, saisies, utilises, comptes, perPropose));

		Map<Long, EpargneDeclaree> retirees = parId(epargnes.findByCustomerIdOrderById(dossier.getCustomerId()),
				EpargneDeclaree::getId);
		if (!perPropose) {
			// Le PER déclaré n'est pas montré pour ce projet : il reste dans la situation.
			retirees.values().removeIf(e -> e.getContenu().type() == TypeEpargne.PER);
		}
		Map<Long, BigDecimal> parEpargne = new HashMap<>();
		boolean change = !Objects.equals(situation.getAdultes(), s.adultes())
				|| !Objects.equals(situation.getEnfants(), s.enfants());
		for (SaisieEpargne saisie : saisies) {
			EpargneDeclaree.Contenu contenu = new EpargneDeclaree.Contenu(saisie.type(), centimes(saisie.montant()));
			EpargneDeclaree epargne;
			if (saisie.id() == null) {
				epargne = epargnes.save(new EpargneDeclaree(dossier.getCustomerId(), contenu));
				change = true;
			} else {
				epargne = connu(retirees.remove(saisie.id()));
				change |= !epargne.getContenu().equals(contenu);
				epargne.modifier(contenu);
			}
			if (saisie.utilise() != null && saisie.utilise().signum() > 0) {
				parEpargne.put(epargne.getId(), centimes(saisie.utilise()));
			}
		}
		Map<String, BigDecimal> parCompte = utilises.stream()
				.collect(Collectors.toMap(CompteUtilise::cle, c -> centimes(c.utilise()), (a, b) -> b, HashMap::new));
		// Compte illisible aujourd'hui : le montant déjà choisi est gardé.
		dossier.getComptesUtilises().forEach((cle, montant) -> {
			if (banque.nonLus().contains(type(cle)) && (perPropose || type(cle) != TypeProduit.PER)) {
				parCompte.putIfAbsent(cle, montant);
			}
		});
		dossier.utiliser(parEpargne, parCompte);
		epargnes.deleteAll(retirees.values());
		situation.declarerFoyer(s.adultes(), s.enfants(), maintenant());
		versionSi(situation, change || !retirees.isEmpty());
	}

	/** Étapes de la situation à remplir, à vérifier (12 mois) ou à compléter pour ce projet. */
	List<Etape> aCompleter(DossierImmobilier d) {
		SituationDeclaree s = lire(d.getCustomerId());
		LocalDate jour = dateMetier.aujourdhui();
		List<Etape> etapes = new ArrayList<>();
		if (!SituationDeclaree.aJour(s.getRevenusLe(), jour)) {
			etapes.add(Etape.REVENUS);
		}
		boolean sansReponse = credits.findByCustomerIdOrderById(d.getCustomerId()).stream()
				.anyMatch(c -> !d.getCreditsSoldes().containsKey(c.getId()));
		if (sansReponse || !SituationDeclaree.aJour(s.getChargesLe(), jour)) {
			etapes.add(Etape.CHARGES);
		}
		boolean trop = epargnes.findByCustomerIdOrderById(d.getCustomerId()).stream().anyMatch(
				e -> utilisable(d, e) && utilise(d, e).compareTo(e.getContenu().montant()) > 0);
		if (trop || !SituationDeclaree.aJour(s.getEpargneLe(), jour)) {
			etapes.add(Etape.EPARGNE);
		}
		return etapes;
	}

	/** CU-604 : ce que la cliente a déclaré et doit justifier pour ce projet. */
	record AJustifier(List<Salaire> salaires, boolean independant, boolean pensionsRecues, boolean loyersRecus,
			boolean pensionVersee, List<CreditDeclare> credits, List<EpargneDeclaree> epargnes) {
	}

	AJustifier aJustifier(DossierImmobilier d) {
		UUID cliente = d.getCustomerId();
		SituationDeclaree s = lire(cliente);
		return new AJustifier(List.copyOf(s.getSalaires()),
				montants(s, TypeRevenu.INDEPENDANT).stream().anyMatch(SituationsDeclarees::declare),
				declare(s.getPensionsRecues()), declare(s.getLoyersRecus()), declare(s.getPensionVersee()),
				credits.findByCustomerIdOrderById(cliente), epargnes.findByCustomerIdOrderById(cliente).stream()
						.filter(e -> utilisable(d, e) && declare(utilise(d, e))).toList());
	}

	/** CU-606 : prêts immobiliers en cours, sauf ceux qui seront soldés avec ce projet. */
	List<CreditDeclare> pretsImmobiliersGardes(DossierImmobilier d) {
		return credits.findByCustomerIdOrderById(d.getCustomerId()).stream()
				.filter(c -> c.getContenu().type() == TypeCredit.IMMOBILIER
						&& !Boolean.TRUE.equals(d.getCreditsSoldes().get(c.getId())))
				.toList();
	}

	private static boolean declare(BigDecimal montant) {
		return montant != null && montant.signum() > 0;
	}

	long version(UUID cliente) {
		return lire(cliente).getVersion();
	}

	/** Fin de conservation de la situation sans dossier ; vide si rien n'est déclaré. */
	LocalDate effaceeLe(UUID cliente) {
		return lire(cliente).getEffaceLe();
	}

	/** Un solde a baissé depuis le choix : le montant utilisé est à revoir avant de confirmer. */
	boolean soldeInsuffisant(DossierImmobilier d, Banque banque) {
		return banque.comptes().stream().anyMatch(c -> compteUtilisable(d, c.type())
				&& d.getComptesUtilises().getOrDefault(c.cle(), BigDecimal.ZERO).compareTo(c.solde()) > 0);
	}

	/** mensualite : assurance comprise, vide si raison explique pourquoi elle n'est pas calculée. */
	VueSituation vue(DossierImmobilier d, BigDecimal mensualite, String raison, Banque banque) {
		UUID cliente = d.getCustomerId();
		SituationDeclaree s = lire(cliente);
		LocalDate jour = dateMetier.aujourdhui();
		LocalDate premier = jour.plusMonths(PREMIER_REMBOURSEMENT_MOIS);
		List<VueCredit> mesCredits = credits.findByCustomerIdOrderById(cliente).stream()
				.map(c -> vue(c, d.getCreditsSoldes().get(c.getId()), premier)).toList();
		boolean loyerCompte = d.getBien().usage() != UsageBien.RESIDENCE_PRINCIPALE;
		Calcul calcul = calculer(s, mesCredits, loyerCompte, mensualite, banque);
		VueRevenus revenus = new VueRevenus(declaration(s.getRevenusLe(), jour), List.copyOf(s.getSalaires()),
				annees(s, TypeRevenu.PRIME), annees(s, TypeRevenu.INDEPENDANT), s.getPensionsRecues(), s.getLoyersRecus());
		VueCharges charges = new VueCharges(declaration(s.getChargesLe(), jour), s.getAucunCredit(), mesCredits,
				s.getLoyerActuel(), loyerCompte, s.getPensionVersee());
		return new VueSituation(s.getVersion(), jour.getYear(), revenus, charges, vueEpargne(d, s, banque, jour),
				banque.credits(), banque.creditsLus() ? null : CREDITS_NON_LUS, banque.comptesLus() ? null : COMPTES_NON_LUS,
				premier, calcul, seuilPct, messageEffort(calcul.tauxEffortPct()), aCalculer(s, calcul, raison),
				s.getRevenusLe() == null ? rappel(cliente) : null);
	}

	private Calcul calculer(SituationDeclaree s, List<VueCredit> mesCredits, boolean loyerCompte, BigDecimal mensualite,
			Banque banque) {
		boolean avecLoyers = s.getLoyersRecus() != null && s.getLoyersRecus().signum() > 0;
		BigDecimal part = avecLoyers
				? baremes.trouver(PART_LOYERS, "Taux d'effort du dossier immobilier non calculé")
						.map(b -> b.get(TypeBareme.LOYERS_RECUS_COMPTES)).orElse(null)
				: null;
		List<BigDecimal> comptes = new ArrayList<>(mesCredits.stream().filter(c -> !Boolean.TRUE.equals(c.solde()))
				.map(VueCredit::mensualite).toList());
		banque.credits().forEach(c -> comptes.add(c.mensualite()));
		boolean declare = s.getRevenusLe() != null && s.getChargesLe() != null;
		return CalculSituation.calculer(new CalculSituation.Entree(s.getSalaires().stream().map(Salaire::montant).toList(),
				montants(s, TypeRevenu.PRIME), montants(s, TypeRevenu.INDEPENDANT), s.getPensionsRecues(), s.getLoyersRecus(),
				part, s.getPensionVersee(), comptes, loyerCompte ? s.getLoyerActuel() : null, declare ? mensualite : null));
	}

	private static String aCalculer(SituationDeclaree s, Calcul calcul, String raison) {
		if (calcul.tauxEffortPct() != null) {
			return null;
		}
		if (raison != null) {
			return raison;
		}
		if (s.getRevenusLe() == null || s.getChargesLe() == null) {
			return "Complétez vos revenus, vos crédits et votre logement.";
		}
		return calcul.revenus() == null ? DossiersImmobiliers.BAREME_ABSENT
				: "Vos revenus comptés doivent être supérieurs à 0 €.";
	}

	/** À 35 % exactement, aucun message. */
	private String messageEffort(BigDecimal effortPct) {
		return effortPct == null || effortPct.compareTo(seuilPct) <= 0 ? null
				: "Votre taux d'effort dépasse " + TauxUsure.libelle(seuilPct) + ", le repère utilisé par les banques. Vous pouvez "
						+ "continuer votre dossier. Un apport plus élevé ou une durée plus longue peut le faire baisser."
						+ SimulateurImmobilier.PLUS_LONGUE;
	}

	private RappelConso rappel(UUID cliente) {
		return declarationsConso.findFirstByCustomerIdOrderByIdDesc(cliente).map(c -> {
			BudgetCliente.Budget b = c.budget();
			return new RappelConso(b.revenusNets(), b.loyerOuCreditImmobilier(), b.creditsEnCours(),
					DateMetier.heureDeParis(c.getDeclareeLe()));
		}).orElse(null);
	}

	private VueEpargne vueEpargne(DossierImmobilier d, SituationDeclaree s, Banque banque, LocalDate jour) {
		List<SaisieEpargne> lignes = epargnes.findByCustomerIdOrderById(d.getCustomerId()).stream()
				.filter(e -> utilisable(d, e))
				.map(e -> new SaisieEpargne(e.getId(), e.getContenu().type(), e.getContenu().montant(), utilise(d, e))).toList();
		List<VueCompte> comptes = banque.comptes().stream().filter(c -> compteUtilisable(d, c.type()))
				.map(c -> new VueCompte(c.cle(), c.type(), c.reference(), c.solde(),
						d.getComptesUtilises().getOrDefault(c.cle(), BigDecimal.ZERO)))
				.toList();
		return new VueEpargne(declaration(s.getEpargneLe(), jour), lignes, comptes, perPropose(d), s.getAdultes(),
				s.getEnfants());
	}

	private static VueCredit vue(CreditDeclare credit, Boolean solde, LocalDate premier) {
		CreditDeclare.Contenu c = credit.getContenu();
		return new VueCredit(credit.getId(), c.type(), c.mensualite(), c.capitalRestant(), c.dateFin(), c.banque(), solde,
				c.dateFin().isBefore(premier));
	}

	private static Declaration declaration(OffsetDateTime le, LocalDate jour) {
		return new Declaration(le == null ? null : DateMetier.heureDeParis(le), le != null && !SituationDeclaree.aJour(le, jour));
	}

	private SituationDeclaree lire(UUID cliente) {
		return situations.findById(cliente).orElseGet(SituationDeclaree::vide);
	}

	private SituationDeclaree verrouiller(UUID cliente, Long versionLue) {
		situations.creerSiAbsente(cliente, dateMetier.aujourdhui().plusMonths(SituationDeclaree.VALIDITE_MOIS));
		SituationDeclaree situation = situations.verrouiller(cliente).orElseThrow(SituationsDeclarees::depassee);
		if (versionLue == null || versionLue != situation.getVersion()) {
			throw depassee();
		}
		return situation;
	}

	private static DemandeRefusee depassee() {
		return new DemandeRefusee(HttpStatus.PRECONDITION_FAILED, VERSION_DEPASSEE);
	}

	/** Une date plus récente ne change pas la version : les confirmations des autres dossiers restent valables. */
	private static void versionSi(SituationDeclaree situation, boolean change) {
		if (change) {
			situation.nouvelleVersion();
		}
	}

	/** Un salaire modifié garde son numéro, donc ses bulletins. Sans numéro connu, un salaire identique garde aussi le sien. */
	private List<Salaire> numeroter(List<Salaire> saisis, List<Salaire> connus) {
		Map<Long, Salaire> libres = connus.stream()
				.collect(Collectors.toMap(Salaire::numero, Function.identity(), (a, b) -> a, LinkedHashMap::new));
		Long[] numeros = saisis.stream().map(s -> libres.remove(s.numero()) == null ? null : s.numero()).toArray(Long[]::new);
		List<Salaire> numerotes = new ArrayList<>();
		for (int i = 0; i < numeros.length; i++) {
			BigDecimal montant = centimes(saisis.get(i).montant());
			Contrat contrat = saisis.get(i).contrat();
			LocalDate debut = saisis.get(i).debut();
			Long numero = numeros[i];
			if (numero == null) {
				numero = libres.values().stream().filter(c -> c.equals(new Salaire(c.numero(), montant, contrat, debut)))
						.map(Salaire::numero).findFirst().orElse(null);
				libres.remove(numero);
			}
			numerotes.add(new Salaire(numero == null ? situations.nouveauNumeroSalaire() : numero, montant, contrat, debut));
		}
		return numerotes;
	}

	private static List<Object> contenuRevenus(SituationDeclaree s) {
		return Arrays.asList(List.copyOf(s.getSalaires()), Set.copyOf(s.getRevenusAnnuels()), s.getPensionsRecues(),
				s.getLoyersRecus());
	}

	private Map<String, String> controlerCharges(SaisieCharges s, List<SaisieCredit> saisis) {
		Map<String, String> champs = new LinkedHashMap<>();
		SimulateurImmobilier.exiger(champs, CHAMP_CREDITS, aucun(s) || !saisis.isEmpty(), AJOUTER_CREDITS);
		SimulateurImmobilier.exiger(champs, CHAMP_CREDITS, !aucun(s) || saisis.isEmpty(), CREDITS_OU_AUCUN);
		SimulateurImmobilier.exiger(champs, CHAMP_CREDITS, saisis.size() <= LIGNES_MAX, TROP_DE_LIGNES);
		for (int i = 0; i < saisis.size(); i++) {
			SaisieCredit c = saisis.get(i);
			String ligne = CHAMP_CREDITS + "-" + i + "-";
			SimulateurImmobilier.exiger(champs, ligne + "type", c.type() != null, SimulateurImmobilier.CHOIX);
			positif(champs, ligne + "mensualite", c.mensualite());
			positif(champs, ligne + "capitalRestant", c.capitalRestant());
			SimulateurImmobilier.exiger(champs, ligne + "dateFin", c.dateFin() != null, DATE);
			SimulateurImmobilier.exiger(champs, ligne + "dateFin",
					c.dateFin() == null || !c.dateFin().isBefore(dateMetier.aujourdhui()), CREDIT_TERMINE);
			SimulateurImmobilier.exiger(champs, ligne + "banque",
					c.banque() == null || c.banque().strip().length() <= BANQUE_MAX, TROP_LONG);
			SimulateurImmobilier.exiger(champs, ligne + "solde", c.solde() != null, SimulateurImmobilier.CHOIX);
		}
		montant(champs, "loyerActuel", s.loyerActuel());
		montant(champs, "pensionVersee", s.pensionVersee());
		return champs;
	}

	private static Map<String, String> controlerEpargne(SaisieEpargnes s, List<SaisieEpargne> saisies,
			List<CompteUtilise> utilises, Map<String, CompteBanque> comptes, boolean perPropose) {
		Map<String, String> champs = new LinkedHashMap<>();
		for (CompteUtilise u : utilises) {
			CompteBanque compte = comptes.get(u.cle());
			String champ = "comptes-" + u.cle();
			SimulateurImmobilier.exiger(champs, champ, compte != null, COMPTE);
			montant(champs, champ, u.utilise());
			SimulateurImmobilier.exiger(champs, champ, perPropose || compte == null || compte.type() != TypeProduit.PER, PER);
			SimulateurImmobilier.exiger(champs, champ, compte == null || u.utilise().compareTo(compte.solde()) <= 0, SOLDE);
		}
		SimulateurImmobilier.exiger(champs, "epargnes", saisies.size() <= LIGNES_MAX, TROP_DE_LIGNES);
		for (int i = 0; i < saisies.size(); i++) {
			SaisieEpargne e = saisies.get(i);
			String ligne = "epargnes-" + i + "-";
			SimulateurImmobilier.exiger(champs, ligne + "type", e.type() != null, SimulateurImmobilier.CHOIX);
			SimulateurImmobilier.exiger(champs, ligne + "type", perPropose || e.type() != TypeEpargne.PER, PER);
			positif(champs, ligne + "montant", e.montant());
			montant(champs, ligne + "utilise", e.utilise());
			SimulateurImmobilier.exiger(champs, ligne + "utilise",
					e.utilise() == null || e.montant() == null || e.utilise().compareTo(e.montant()) <= 0, UTILISE);
		}
		SimulateurImmobilier.exiger(champs, "adultes",
				s.adultes() != null && s.adultes() >= 1 && s.adultes() <= PERSONNES_MAX, ADULTES);
		SimulateurImmobilier.exiger(champs, "enfants",
				s.enfants() != null && s.enfants() >= 0 && s.enfants() <= PERSONNES_MAX, ENFANTS);
		return champs;
	}

	/** Les dernières années terminées : en 2026, 2025 puis 2024... ; une année vide n'est pas comptée. */
	private Set<RevenuAnnuel> annees(Map<String, String> champs, String champ, TypeRevenu type,
			Map<Integer, BigDecimal> saisie, int nombre) {
		int annee = dateMetier.aujourdhui().getYear();
		Set<RevenuAnnuel> revenus = new HashSet<>();
		(saisie == null ? Map.<Integer, BigDecimal>of() : saisie).forEach((a, montant) -> {
			if (montant != null) {
				montant(champs, champ + "-" + a, montant);
				SimulateurImmobilier.exiger(champs, champ + "-" + a, a < annee && a >= annee - nombre,
						"Indiquez les " + nombre + " dernières années");
				if (SimulateurImmobilier.valide(montant)) {
					revenus.add(new RevenuAnnuel(type, a, centimes(montant)));
				}
			}
		});
		return revenus;
	}

	private static Map<Integer, BigDecimal> annees(SituationDeclaree s, TypeRevenu type) {
		return s.getRevenusAnnuels().stream().filter(r -> r.type() == type)
				.collect(Collectors.toMap(RevenuAnnuel::annee, RevenuAnnuel::montant));
	}

	private static List<BigDecimal> montants(SituationDeclaree s, TypeRevenu type) {
		return List.copyOf(annees(s, type).values());
	}

	private static boolean perPropose(DossierImmobilier d) {
		return d.getBien().usage() == UsageBien.RESIDENCE_PRINCIPALE;
	}

	private static boolean utilisable(DossierImmobilier d, EpargneDeclaree e) {
		return perPropose(d) || e.getContenu().type() != TypeEpargne.PER;
	}

	private static boolean compteUtilisable(DossierImmobilier d, TypeProduit type) {
		return perPropose(d) || type != TypeProduit.PER;
	}

	private static BigDecimal utilise(DossierImmobilier d, EpargneDeclaree e) {
		return d.getEpargnesUtilisees().getOrDefault(e.getId(), BigDecimal.ZERO);
	}

	private static TypeProduit type(String cle) {
		return TypeProduit.valueOf(cle.substring(0, cle.indexOf(':')));
	}

	private static boolean aucun(SaisieCharges s) {
		return Boolean.TRUE.equals(s.aucunCredit());
	}

	private static <T> T connu(T ligne) {
		if (ligne == null) {
			throw depassee();
		}
		return ligne;
	}

	private static <T> Map<Long, T> parId(Collection<T> lignes, Function<T, Long> id) {
		return lignes.stream().collect(Collectors.toMap(id, Function.identity(), (a, b) -> a, HashMap::new));
	}

	private static <T> List<T> liste(List<T> lignes) {
		return lignes == null ? List.of() : lignes.stream().filter(Objects::nonNull).toList();
	}

	private static void montant(Map<String, String> champs, String champ, BigDecimal montant) {
		SimulateurImmobilier.exiger(champs, champ, SimulateurImmobilier.valide(montant), SimulateurImmobilier.MONTANT);
	}

	private static void positif(Map<String, String> champs, String champ, BigDecimal montant) {
		SimulateurImmobilier.exiger(champs, champ, montant != null && montant.signum() > 0, MONTANT_POSITIF);
		montant(champs, champ, montant);
	}

	private static void refuserSi(Map<String, String> champs) {
		if (!champs.isEmpty()) {
			throw new SimulationImmoRefusee(SimulateurImmobilier.SAISIE_A_VERIFIER, champs);
		}
	}

	/** Même écriture qu'en base, pour comparer deux déclarations. */
	private static BigDecimal centimes(BigDecimal montant) {
		return montant == null ? null : montant.setScale(2);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
