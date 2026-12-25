package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.AssuranceEmprunteur.Etat;
import com.example.compteunique.credit.AssuranceEmprunteur.TypeAssurance;
import com.example.compteunique.credit.AssurancesEmprunteur.ChoixAutre;
import com.example.compteunique.credit.AssurancesEmprunteur.ChoixBanque;
import com.example.compteunique.credit.AssurancesEmprunteur.ConfirmationAssurance;
import com.example.compteunique.credit.AssurancesEmprunteur.VueAssurance;
import com.example.compteunique.credit.AssurancesEmprunteur.VueChoix;
import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.credit.CreditDeclare.TypeCredit;
import com.example.compteunique.credit.DocumentsImmobiliers.VueFichier;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Cout;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.DossierImmobilier.OrigineApport;
import com.example.compteunique.credit.DossiersImmobiliers.Confirmation;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieBien;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieCout;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieFinancement;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FichierDocument.Format;
import com.example.compteunique.credit.PlanFinancement.Contenu;
import com.example.compteunique.credit.PlansFinancement.Choix;
import com.example.compteunique.credit.PlansFinancement.Validation;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.credit.SituationDeclaree.Contrat;
import com.example.compteunique.credit.SituationDeclaree.Salaire;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCharges;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCredit;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargnes;
import com.example.compteunique.credit.SituationsDeclarees.SaisieRevenus;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.messagerie.Messagerie;

// CU-606 : règles de l'assurance, avec les vrais services du dossier, du plan et de la situation ; seuls la base, l'assureur et
// le stockage des fichiers sont simulés. Base réelle : AssuranceEmprunteurIT.
class AssurancesEmprunteurTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 25);
	private static final LocalDate LIMITE = LocalDate.of(2027, 3, 31);
	private static final Banque BANQUE = new Banque(List.of(), List.of(), Set.of());

	private final Compte compte = mock(Compte.class);
	private final CompteService comptes = mock(CompteService.class);
	private final DossierImmobilierRepository depots = mock(DossierImmobilierRepository.class);
	private final PlanFinancementRepository depotPlans = mock(PlanFinancementRepository.class);
	private final AssuranceEmprunteurRepository depotAssurances = mock(AssuranceEmprunteurRepository.class);
	private final SituationDeclareeRepository depotSituations = mock(SituationDeclareeRepository.class);
	private final CreditDeclareRepository depotCredits = mock(CreditDeclareRepository.class);
	private final SimulationImmobiliereRepository simulations = mock(SimulationImmobiliereRepository.class);
	private final DossierRepository ouvertures = mock(DossierRepository.class);
	private final DocumentsImmobiliers documents = mock(DocumentsImmobiliers.class);
	private final Messagerie messagerie = mock(Messagerie.class);
	private final Assureur assureur = mock(Assureur.class);
	private final Baremes baremes = mock(Baremes.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final Dossier ouverture = mock(Dossier.class);
	private final SituationsDeclarees situations = new SituationsDeclarees(depotSituations, depotCredits,
			mock(EpargneDeclareeRepository.class), mock(SituationFinanciereRepository.class), baremes, dateMetier, d("35"));
	private final FinancementDossier financement = new FinancementDossier(baremes, depotPlans, depotAssurances, situations,
			ouvertures, dateMetier);
	private final DossiersImmobiliers dossiers = new DossiersImmobiliers(comptes, depots, simulations,
			new SimulateurImmobilier(comptes, baremes, mock(FraisNotaire.class), mock(BudgetCliente.class), simulations,
					dateMetier, fonctionnalites, d("35")),
			situations, financement, dateMetier, fonctionnalites);
	private final PlansFinancement plans = new PlansFinancement(dossiers, depotPlans, situations, financement, dateMetier);
	private AssurancesEmprunteur assurances = service(assureur);

	private final Map<TypeBareme, BigDecimal> valeurs = new EnumMap<>(TypeBareme.class);
	private final SituationDeclaree situation = SituationDeclaree.vide();
	private final List<CreditDeclare> credits = new ArrayList<>();
	private final List<AssuranceEmprunteur> enBase = new ArrayList<>();
	private long prochain = 1;

	private static BigDecimal d(String valeur) {
		return valeur == null ? null : new BigDecimal(valeur);
	}

	private AssurancesEmprunteur service(Assureur branche) {
		@SuppressWarnings("unchecked")
		ObjectProvider<Assureur> fourni = mock(ObjectProvider.class);
		when(fourni.getIfAvailable(any())).thenAnswer(a -> branche == null ? a.<Supplier<Assureur>>getArgument(0).get() : branche);
		return new AssurancesEmprunteur(dossiers, new AssurancesEmprunteur.Stockage(depots, depotAssurances, depotPlans, ouvertures),
				financement, situations, documents, new FicheAssurance(fonctionnalites), fourni, messagerie, dateMetier,
				new TransactionTemplate(mock(PlatformTransactionManager.class)));
	}

	@BeforeEach
	void contexte() {
		valeurs.putAll(Map.of(TypeBareme.USURE_IMMO_10_A_20_ANS, d("4.68"), TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("5.40"),
				TypeBareme.TAUX_IMMO_10_A_15_ANS, d("3.55"), TypeBareme.TAUX_IMMO_15_A_20_ANS, d("3.80"),
				TypeBareme.TAUX_IMMO_20_A_25_ANS, d("3.90"), TypeBareme.ASSURANCE_IMMO, d("0.30"),
				TypeBareme.FRAIS_DOSSIER_IMMO, d("1000"), TypeBareme.GARANTIE_IMMO, d("1.33"),
				TypeBareme.CAUTION_PART_RENDUE, d("0.70")));
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getDossierId()).thenReturn(9L);
		when(compte.isActif()).thenReturn(true);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(ouvertures.findById(9L)).thenReturn(Optional.of(ouverture));
		when(ouverture.getEmail()).thenReturn("cliente@example.test");
		naissance("1991-06-15");
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(dateMetier.maintenant()).thenReturn(JOUR.atTime(10, 0).atZone(DateMetier.PARIS));
		when(fonctionnalites.etats()).thenReturn(Map.of("demande-credit-immo", true));
		when(baremes.trouver(any(), any())).thenAnswer(a -> Optional.of(Map.copyOf(valeurs)));
		when(depotSituations.findById(CLIENTE)).thenReturn(Optional.of(situation));
		when(depotSituations.verrouiller(CLIENTE)).thenReturn(Optional.of(situation));
		depots();
		fichiers();
	}

	private void depots() {
		when(depotCredits.findByCustomerIdOrderById(CLIENTE)).thenAnswer(a -> List.copyOf(credits));
		when(depotCredits.save(any())).thenAnswer(a -> numeroter(credits, a.getArgument(0)));
		doAnswer(a -> credits.removeAll(List.copyOf(a.getArgument(0)))).when(depotCredits).deleteAll(any());
		when(depots.save(any())).thenAnswer(a -> {
			DossierImmobilier dossier = a.getArgument(0);
			ReflectionTestUtils.setField(dossier, "id", 1L);
			when(depots.verrouiller(anyLong(), eq(CLIENTE))).thenReturn(Optional.of(dossier));
			when(depots.findByIdAndCustomerId(any(), eq(CLIENTE))).thenReturn(Optional.of(dossier));
			when(depots.findByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(List.of(dossier));
			return dossier;
		});
		when(depotPlans.findById(1L)).thenReturn(Optional.empty());
		when(depotPlans.save(any())).thenAnswer(a -> {
			when(depotPlans.findById(1L)).thenReturn(Optional.of(a.getArgument(0)));
			return a.getArgument(0);
		});
		when(depotAssurances.findByDossierIdOrderById(1L)).thenAnswer(a -> List.copyOf(enBase));
		when(depotAssurances.save(any())).thenAnswer(a -> numeroter(enBase, a.getArgument(0)));
		doAnswer(a -> enBase.removeIf(x -> x.getId().equals(a.getArgument(0)))).when(depotAssurances).effacer(any());
		when(depotAssurances.findById(any()))
				.thenAnswer(a -> enBase.stream().filter(x -> x.getId().equals(a.getArgument(0))).findFirst());
		when(depotAssurances.dossierDeLaDemande(any()))
				.thenAnswer(a -> enBase.stream().filter(x -> x.getId().equals(a.getArgument(0))).findFirst().map(x -> 1L));
	}

	private void fichiers() {
		when(documents.suivreContrat(anyLong(), any())).thenAnswer(a -> a.<Supplier<?>>getArgument(1).get());
		when(documents.preparerContrat(any(), anyLong(), anyLong(), any())).thenReturn(mock(Chiffre.class));
		when(documents.enregistrerContrat(any(), anyLong(), any())).thenAnswer(a -> 100 + prochain++);
		when(documents.contrat(anyLong(), any()))
				.thenAnswer(a -> new VueFichier(a.getArgument(1), "contrat.pdf", Format.PDF, 10, null));
	}

	private <T> T numeroter(List<T> table, T ligne) {
		ReflectionTestUtils.setField(ligne, "id", prochain++);
		table.add(ligne);
		return ligne;
	}

	private void naissance(String jour) {
		when(ouverture.getDateNaissance()).thenReturn(LocalDate.parse(jour));
	}

	private void repond(Decision decision, String tarif) {
		when(assureur.demander(any(), anyLong())).thenReturn(new Reponse(decision, d(tarif)));
	}

	private long version() {
		return dossiers.consulter(JETON, 1).version();
	}

	private void decrire(UsageBien usage, LocalDate limite) {
		dossiers.decrire(JETON, 1, new SaisieBien(version(), new Bien(limite == null ? Avancement.OFFRE_ACCEPTEE : Avancement.SIGNE,
				NatureBien.NEUF, usage, null, "Bordeaux", d("70"), null, usage == UsageBien.LOCATION ? d("900") : null, limite)));
	}

	private void emprunter(String montant) {
		dossiers.financer(JETON, 1, new SaisieFinancement(version(), d("273780").subtract(d(montant)), Set.of(OrigineApport.EPARGNE),
				d("20")));
	}

	/** solde : vide, question sans réponse. */
	private void pretEnCours(String capital, Boolean solde) {
		List<SaisieCredit> saisies = capital == null ? List.of() : List.of(new SaisieCredit(null, TypeCredit.IMMOBILIER, d("400"),
				d(capital), LocalDate.of(2040, 1, 1), null, solde));
		dossiers.declarerCharges(JETON, 1, new SaisieCharges(version(), situation.getVersion(), saisies.isEmpty(), saisies, null, null),
				BANQUE);
	}

	private void confirmerLeDossier() {
		dossiers.confirmer(JETON, 1, new Confirmation(version(), situation.getVersion(), true), BANQUE);
	}

	private void choisirPlan(String duree, int decalage, int jour) {
		plans.choisir(JETON, 1, new Choix(version(), d(duree), decalage, jour), BANQUE);
	}

	private void validerPlan() {
		Contenu p = plans.consulter(JETON, 1, BANQUE).plan().plan();
		plans.valider(JETON, 1, new Validation(version(), p.mensualite(), p.coutTotal(), p.taegPct()), BANQUE);
	}

	/** Prêt de l'exemple : 200 000 € sur 20 ans, date limite au 31/03/2027, plan validé, fiche ouverte. */
	private void planValide() {
		planValide("200000", null, null);
	}

	private void planValide(String montant, String capitalEnCours, Boolean solde) {
		dossiers.commencer(JETON, null);
		decrire(UsageBien.RESIDENCE_PRINCIPALE, LIMITE);
		dossiers.chiffrer(JETON, 1, new SaisieCout(version(), new Cout(d("250000"), d("0"), d("5000"), d("18780"), null)));
		emprunter(montant);
		dossiers.declarerRevenus(JETON, 1, new SaisieRevenus(version(), situation.getVersion(),
				List.of(new Salaire(null, d("4500"), Contrat.CDI, LocalDate.of(2019, 9, 2))), null, null, null, null), BANQUE);
		pretEnCours(capitalEnCours, solde);
		dossiers.declarerEpargne(JETON, 1, new SaisieEpargnes(version(), situation.getVersion(), List.of(), List.of(), 1, 0), BANQUE);
		confirmerLeDossier();
		choisirPlan("20", 0, 5);
		validerPlan();
		assurances.ouvrirLaFiche(JETON, 1);
	}

	private void reconfirmerEtValider() {
		confirmerLeDossier();
		validerPlan();
	}

	private VueAssurance lire() {
		return assurances.consulter(JETON, 1).assurance();
	}

	private VueAssurance banque(Integer... parts) {
		return banque(false, parts);
	}

	private VueAssurance banque(boolean effacer, Integer... parts) {
		return assurances.choisirLaBanque(JETON, 1, new ChoixBanque(version(), parts.length == 0 ? null
				: Map.of(credits.get(0).getId(), BigDecimal.valueOf(parts[0])), effacer)).assurance();
	}

	private static List<MultipartFile> fichier() {
		return List.of(new MockMultipartFile("fichier", "contrat.pdf", "application/pdf", new byte[] { 1 }));
	}

	private VueAssurance autre(boolean effacer, List<MultipartFile> fichier) {
		return assurances.choisirUnAutreAssureur(JETON, 1, new ChoixAutre(version(), " Assur Test ", d("7200"), d("2880"), effacer),
				fichier).assurance();
	}

	private void accepterContrat() {
		assurances.etudier(compte, lire().enCours().numero(), Set.of(), null);
	}

	private AssurancesEmprunteur.EnsembleAssurance confirmer(boolean effacer) {
		VueChoix c = lire().enCours();
		return assurances.confirmer(JETON, 1, new ConfirmationAssurance(version(), c.numero(), c.plan().mensualite(),
				c.plan().coutTotal(), c.plan().taegPct(), effacer));
	}

	private void autreConfirmee() {
		autre(false, fichier());
		accepterContrat();
		confirmer(false);
	}

	private static Map<String, String> champs(Runnable action) {
		return catchThrowableOfType(SimulationImmoRefusee.class, action::run).getChamps();
	}

	private List<String> planARevalider() {
		return plans.consulter(JETON, 1, BANQUE).plan().valide().aRevalider();
	}

	@Test
	@DisplayName("Étape fermée tant qu'aucun plan n'est validé ; plan à valider de nouveau ou confirmation à refaire : lecture seule")
	void etapeFermee() {
		planValide();
		assertThat(dossiers.consulter(JETON, 1).assurance().ouverte()).isTrue();
		assertThat(lire().lecture()).isNull();
		choisirPlan("25", 0, 5);
		assertThat(lire().lecture()).isEqualTo(AssurancesEmprunteur.PLAN_A_REVALIDER);
		assertThatThrownBy(this::banque).hasMessage(AssurancesEmprunteur.PLAN_A_REVALIDER);
		emprunter("190000");
		assertThat(lire().lecture()).isEqualTo(AssurancesEmprunteur.CONFIRMATION_A_REFAIRE);
		assertThatThrownBy(() -> autre(false, fichier())).hasMessage(AssurancesEmprunteur.CONFIRMATION_A_REFAIRE);
	}

	@Test
	@DisplayName("Fiche jamais ouverte : le choix demande de l'ouvrir ; la date de la première ouverture est gardée")
	void ficheDInformation() {
		planValide();
		DossierImmobilier dossier = depots.verrouiller(1L, CLIENTE).orElseThrow();
		ReflectionTestUtils.setField(dossier, "ficheAssuranceLe", null);
		assertThatThrownBy(this::banque).hasMessage(AssurancesEmprunteur.FICHE);
		assertThatThrownBy(() -> autre(false, fichier())).hasMessage(AssurancesEmprunteur.FICHE);
		assertThat(enBase).isEmpty();
		long avant = version();
		assertThat(assurances.ouvrirLaFiche(JETON, 1).parties()).hasSize(7);
		when(dateMetier.maintenant()).thenReturn(JOUR.plusDays(3).atTime(9, 0).atZone(DateMetier.PARIS));
		assurances.ouvrirLaFiche(JETON, 1);
		assertThat(lire().ficheLe()).isEqualTo("2026-12-25T10:00:00+01:00");
		assertThat(version()).isEqualTo(avant);
	}

	@Test
	@DisplayName("Fiche : mention provisoire hors production, étude d'un autre contrat sans frais, taux du prêt inchangé")
	void texteDeLaFiche() {
		FicheAssurance fiche = new FicheAssurance(fonctionnalites);
		assertThat(fiche.lire().mention()).isNull();
		when(fonctionnalites.etats()).thenReturn(Map.of("outils-test", true));
		assertThat(fiche.lire().mention()).isEqualTo("Version provisoire");
		assertThat(fiche.lire().parties().toString()).contains("La banque ne demande aucun frais pour étudier un autre contrat.",
				"Le taux de votre prêt ne change pas selon votre choix.", "10 jours ouvrés", "perte d'emploi n'est pas exigée");
	}

	@Test
	@DisplayName("Logement à louer : seuls le décès et la perte totale d'autonomie sont exigés")
	void garantiesSelonLUsage() {
		planValide();
		assertThat(lire().garanties()).hasSize(4);
		decrire(UsageBien.LOCATION, LIMITE);
		assertThat(lire().garanties()).containsExactly(GarantieAssurance.DECES, GarantieAssurance.PERTE_AUTONOMIE);
	}

	@Test
	@DisplayName("Assurance de la banque : 50 €, 4 800 €, 12 000 € et 0,50 % ; avec 24 mois de décalage, 50 € et 13 200 €")
	void coutDeLaBanque() {
		planValide();
		var c = lire().banque();
		assertThat(c.mensuel()).isEqualByComparingTo("50");
		assertThat(c.huitAns()).isEqualByComparingTo("4800");
		assertThat(c.total()).isEqualByComparingTo("12000");
		assertThat(c.tauxAnnuelPct()).isEqualByComparingTo("0.50");
		choisirPlan("20", 24, 5);
		c = lire().banque();
		assertThat(c.mensuel()).isEqualByComparingTo("50");
		assertThat(c.total()).isEqualByComparingTo("13200");
	}

	@Test
	@DisplayName("35 ans, sans autre prêt : acceptée tout de suite, l'assureur n'est jamais appelé (précision 7)")
	void sansQuestionnaire() {
		planValide();
		VueChoix c = banque().enCours();
		assertThat(c.etat()).isEqualTo(Etat.ACCEPTEE);
		assertThat(c.sansQuestionnaire()).isTrue();
		assertThat(c.plan().mensualite()).isEqualByComparingTo("1240.99");
		verify(assureur, never()).demander(any(), anyLong());
		verify(messagerie, never()).envoyerEmail(any(), any(), any());
		assertThat(dossiers.consulter(JETON, 1).assurance().type()).isNull();
		confirmer(false);
		assertThat(dossiers.consulter(JETON, 1).assurance().type()).isEqualTo(TypeAssurance.BANQUE);
	}

	@ParameterizedTest
	@CsvSource({ "200000, , , 1991-06-15, true", "200001, , , 1991-06-15, false", "150000, 80000, 50, 1991-06-15, true",
			"150000, 80000, 100, 1991-06-15, false", "200000, , , 1987-04-01, true", "200000, , , 1987-03-31, false" })
	@DisplayName("Seuils : 200 000 € compris, part des prêts en cours, 60 ans le lendemain ou le jour de la fin du prêt")
	void seuils(String montant, String capital, Integer part, String naissance, boolean sansQuestion) {
		naissance(naissance);
		repond(Decision.EN_ATTENTE, null);
		planValide(montant, capital, false);
		VueChoix c = (part == null ? banque() : banque(part)).enCours();
		assertThat(c.sansQuestionnaire()).isEqualTo(sansQuestion);
		assertThat(c.etat()).isEqualTo(sansQuestion ? Etat.ACCEPTEE : Etat.EN_ATTENTE);
		verify(assureur, times(sansQuestion ? 0 : 1)).demander(CLIENTE, c.numero());
	}

	@Test
	@DisplayName("Prêt en cours soldé avec le projet : ni demandé ni compté")
	void pretSolde() {
		planValide("200000", "80000", true);
		assertThat(lire().pretsEnCours()).isEmpty();
		assertThat(banque().enCours().sansQuestionnaire()).isTrue();
	}

	@Test
	@DisplayName("Part assurée absente, à virgule ou hors limites : message sur le champ, rien n'est enregistré")
	void partsRefusees() {
		planValide("150000", "80000", false);
		String champ = "part-" + credits.get(0).getId();
		assertThat(champs(this::banque)).containsOnly(Map.entry(champ, AssurancesEmprunteur.PART));
		assertThat(champs(() -> banque(101))).containsOnlyKeys(champ);
		assertThat(champs(() -> banque(-1))).containsOnlyKeys(champ);
		assertThat(champs(() -> assurances.choisirLaBanque(JETON, 1, new ChoixBanque(version(),
				Map.of(credits.get(0).getId(), d("50.5")), null)))).containsOnlyKeys(champ);
		assertThat(enBase).isEmpty();
		assertThat(banque(0).pretsEnCours().get(0).part()).isZero();
	}

	@Test
	@DisplayName("Réponse en attente, puis reçue : e-mail sans détail ; elle ne s'applique qu'une fois")
	void enAttentePuisReponse() {
		repond(Decision.EN_ATTENTE, null);
		planValide("200001", null, null);
		long numero = banque().enCours().numero();
		assertThatThrownBy(() -> confirmer(false)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> assurances.confirmer(JETON, 1, new ConfirmationAssurance(version(), numero, null, null, null, null)))
				.hasMessage(AssurancesEmprunteur.PAS_ACCEPTEE);
		assurances.recevoir(compte, numero, new Reponse(Decision.REFUSEE, null));
		assertThat(lire().enCours().etat()).isEqualTo(Etat.REFUSEE);
		verify(messagerie).envoyerEmail("cliente@example.test", "Une réponse est disponible dans votre espace",
				"Bonjour,\n\nUne réponse est disponible dans votre espace. Connectez-vous pour la voir.");
		assertThatThrownBy(() -> assurances.recevoir(compte, numero, new Reponse(Decision.ACCEPTEE, null)))
				.hasMessage(AssurancesEmprunteur.PLUS_EN_COURS);
		assertThat(banque().enCours().numero()).isNotEqualTo(numero);
	}

	@Test
	@DisplayName("Réponse arrivée après un changement de choix : elle ne s'applique pas au nouveau choix")
	void reponseTardive() {
		repond(Decision.EN_ATTENTE, null);
		planValide("200001", null, null);
		long ancien = banque().enCours().numero();
		autre(false, fichier());
		assertThatThrownBy(() -> assurances.recevoir(compte, ancien, new Reponse(Decision.ACCEPTEE, null)))
				.hasMessage(AssurancesEmprunteur.PLUS_EN_COURS);
		assertThat(lire().enCours().etat()).isEqualTo(Etat.EN_ETUDE);
		// Le choix change pendant l'appel lui-même : la réponse est ignorée.
		when(assureur.demander(any(), anyLong())).thenAnswer(a -> {
			autre(false, fichier());
			return new Reponse(Decision.ACCEPTEE, null);
		});
		assertThat(banque(true).enCours().type()).isEqualTo(TypeAssurance.AUTRE);
		assertThat(lire().enCours().etat()).isEqualTo(Etat.EN_ETUDE);
	}

	@Test
	@DisplayName("Assureur indisponible, en panne, sans prix ou absent : rien n'est perdu, même numéro au nouvel essai")
	void indisponible() {
		planValide("150000", "80000", false);
		repond(Decision.INDISPONIBLE, null);
		VueAssurance v = banque(100);
		assertThat(v.enCours().etat()).isEqualTo(Etat.A_ENVOYER);
		assertThat(v.pretsEnCours().get(0).part()).isEqualTo(100);
		long numero = v.enCours().numero();
		when(assureur.demander(any(), anyLong())).thenThrow(new IllegalStateException("panne"));
		assertThat(banque(100).enCours().etat()).isEqualTo(Etat.A_ENVOYER);
		org.mockito.Mockito.reset(assureur);
		repond(Decision.AVEC_CONDITIONS, null);
		assertThat(banque(100).enCours().etat()).isEqualTo(Etat.A_ENVOYER);
		assurances = service(null);
		assertThat(banque(100).enCours().etat()).isEqualTo(Etat.A_ENVOYER);
		assurances = service(assureur);
		repond(Decision.ACCEPTEE, null);
		v = banque(100);
		assertThat(v.enCours().numero()).isEqualTo(numero);
		assertThat(v.enCours().etat()).isEqualTo(Etat.ACCEPTEE);
	}

	@Test
	@DisplayName("Acceptée avec conditions, 0,45 % : 75 € au lieu de 50 €, mensualité de 1 265,99 € ; elle doit confirmer")
	void avecConditions() {
		naissance("1987-03-31");
		repond(Decision.AVEC_CONDITIONS, "0.45");
		planValide();
		VueAssurance v = banque();
		assertThat(v.banque().mensuel()).isEqualByComparingTo("50");
		assertThat(v.enCours().cout().mensuel()).isEqualByComparingTo("75");
		assertThat(v.enCours().plan().mensualite()).isEqualByComparingTo("1265.99");
		assertThat(plans.consulter(JETON, 1, BANQUE).plan().plan().mensualite()).isEqualByComparingTo("1240.99");
		var apres = confirmer(false);
		assertThat(apres.dossier().plan().mensualite()).isEqualByComparingTo("1265.99");
		assertThat(planARevalider()).isEmpty();
	}

	@Test
	@DisplayName("Autre assureur : 7 200 €, « En étude », plan inchangé ; accepté puis confirmé : 1 220,99 €, 4,39 %, 0,30 %, plan validé")
	void autreAssureur() {
		planValide();
		VueAssurance v = autre(false, fichier());
		assertThat(v.enCours().etat()).isEqualTo(Etat.EN_ETUDE);
		assertThat(v.enCours().nomAssureur()).isEqualTo("Assur Test");
		assertThat(v.enCours().cout().mensuel()).isEqualByComparingTo("30");
		assertThat(plans.consulter(JETON, 1, BANQUE).plan().plan().mensualite()).isEqualByComparingTo("1240.99");
		accepterContrat();
		when(dateMetier.maintenant()).thenReturn(LocalDate.of(2027, 1, 10).atTime(9, 0).atZone(DateMetier.PARIS));
		var apres = confirmer(false);
		assertThat(apres.assurance().enCours()).isNull();
		assertThat(apres.assurance().confirmee().cout().tauxAnnuelPct()).isEqualByComparingTo("0.30");
		assertThat(apres.assurance().lecture()).isNull();
		assertThat(apres.dossier().effaceLe()).isEqualTo("2027-07-10");
		assertThat(apres.dossier().confirmeLe()).isNotNull();
		var plan = plans.consulter(JETON, 1, BANQUE).plan();
		assertThat(plan.valide().aRevalider()).isEmpty();
		assertThat(plan.valide().le()).isEqualTo("2026-12-25T10:00:00+01:00");
		assertThat(plan.valide().contenu()).isEqualTo(plan.plan());
		assertThat(plan.plan().mensualite()).isEqualByComparingTo("1220.99");
		assertThat(plan.plan().taegPct()).isEqualByComparingTo("4.39");
		assertThat(plan.plan().tauxAnnuelAssurancePct()).isEqualByComparingTo("0.30");
	}

	@Test
	@DisplayName("Contrat refusé : raisons et garanties qui manquent, puis dépôt d'un autre contrat")
	void contratRefuse() {
		planValide();
		long numero = autre(false, fichier()).enCours().numero();
		assurances.etudier(compte, numero, Set.of(GarantieAssurance.ARRET_TRAVAIL, GarantieAssurance.INVALIDITE), "Garanties absentes.");
		VueChoix c = lire().enCours();
		assertThat(c.etat()).isEqualTo(Etat.REFUSEE);
		assertThat(c.garantiesManquantes()).containsExactly(GarantieAssurance.INVALIDITE, GarantieAssurance.ARRET_TRAVAIL);
		assertThat(c.texteRefus()).isEqualTo("Garanties absentes.");
		assertThat(c.aRevoir()).isEmpty();
		assertThatThrownBy(() -> assurances.etudier(compte, numero, Set.of(), null)).hasMessage(AssurancesEmprunteur.PLUS_EN_COURS);
		assertThat(autre(true, fichier()).enCours().etat()).isEqualTo(Etat.EN_ETUDE);
	}

	@Test
	@DisplayName("Saisie incohérente, vide ou sans contrat : message sur chaque champ, rien n'est enregistré ni contrôlé")
	void saisieIncoherente() {
		planValide();
		assertThat(champs(() -> assurances.choisirUnAutreAssureur(JETON, 1, new ChoixAutre(version(), "A", d("7200"), d("7200.01"), null),
				fichier()))).containsOnly(Map.entry("coutHuitAns", AssurancesEmprunteur.HUIT_ANS_TROP_ELEVE));
		assertThat(champs(() -> assurances.choisirUnAutreAssureur(JETON, 1, new ChoixAutre(version(), " ", null, d("0"), null), null)))
				.containsOnlyKeys("nom", "coutTotal", "coutHuitAns", "fichier");
		assertThat(champs(() -> assurances.choisirUnAutreAssureur(JETON, 1,
				new ChoixAutre(version(), "A".repeat(101), d("7200.001"), d("10"), null), List.of())))
				.containsOnlyKeys("nom", "coutTotal", "fichier");
		assertThat(enBase).isEmpty();
		verify(documents, never()).preparerContrat(any(), anyLong(), anyLong(), any());
	}

	@Test
	@DisplayName("TAEG au-dessus du taux d'usure avec l'assurance choisie : même message que dans le plan ; confirmation possible")
	void tauxUsure() {
		naissance("1987-03-31");
		repond(Decision.AVEC_CONDITIONS, "0.45");
		planValide();
		valeurs.put(TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("4.70"));
		String message = banque().enCours().messageUsure();
		assertThat(message).contains("4,83 %", "4,70 %", "taux d'usure");
		confirmer(false);
		var plan = plans.consulter(JETON, 1, BANQUE).plan();
		assertThat(plan.messageUsure()).isEqualTo(message);
		assertThat(plan.valide().aRevalider()).isEmpty();
	}

	@Test
	@DisplayName("Durée changée : à revoir avec la raison, et valable de nouveau si elle revient ; jour de prélèvement : rien")
	void aRevoir() {
		planValide();
		banque();
		confirmer(false);
		choisirPlan("20", 0, 10);
		validerPlan();
		assertThat(lire().confirmee().aRevoir()).isEmpty();
		choisirPlan("25", 0, 10);
		validerPlan();
		assertThat(lire().confirmee().aRevoir()).containsExactly("La durée de remboursement a changé.");
		assertThat(lire().confirmee().cout().tauxAnnuelPct()).isNull();
		assertThat(dossiers.consulter(JETON, 1).assurance().aRevoir()).isTrue();
		choisirPlan("20", 0, 10);
		validerPlan();
		assertThat(lire().confirmee().aRevoir()).isEmpty();
		choisirPlan("20", 12, 10);
		assertThat(lire().confirmee().aRevoir()).containsExactly("Le début de remboursement a changé.");
		choisirPlan("20", 0, 10);
		emprunter("190000");
		assertThat(lire().confirmee().aRevoir()).containsExactly("Le montant de votre prêt a changé.");
		emprunter("200000");
		decrire(UsageBien.RESIDENCE_SECONDAIRE, LIMITE);
		assertThat(lire().confirmee().aRevoir()).containsExactly("L'usage du logement a changé.");
	}

	@Test
	@DisplayName("Précision 1 : date limite, à revoir seulement sans questionnaire et si le prêt ne finit plus avant les 60 ans")
	void dateLimiteChangee() {
		naissance("1987-04-10");
		planValide();
		banque();
		confirmer(false);
		decrire(UsageBien.RESIDENCE_PRINCIPALE, LocalDate.of(2027, 4, 9));
		assertThat(lire().confirmee().aRevoir()).isEmpty();
		decrire(UsageBien.RESIDENCE_PRINCIPALE, LocalDate.of(2027, 4, 10));
		assertThat(lire().confirmee().aRevoir()).singleElement().asString().contains("avant vos 60 ans");
		assertThat(planARevalider()).isEmpty();

		confirmerLeDossier();
		repond(Decision.ACCEPTEE, null);
		assertThat(banque().enCours().sansQuestionnaire()).isFalse();
		confirmer(false);
		decrire(UsageBien.RESIDENCE_PRINCIPALE, LocalDate.of(2027, 6, 30));
		assertThat(lire().confirmee().aRevoir()).isEmpty();

		confirmerLeDossier();
		autreConfirmee();
		decrire(UsageBien.RESIDENCE_PRINCIPALE, LocalDate.of(2027, 12, 31));
		assertThat(lire().confirmee().aRevoir()).isEmpty();
	}

	@Test
	@DisplayName("Sans date limite, le temps qui passe ne remet pas en cause un accord ; date passée : à mettre à jour avant de choisir")
	void sansDateLimite() {
		naissance("1987-04-01");
		planValide();
		decrire(UsageBien.RESIDENCE_PRINCIPALE, null);
		confirmerLeDossier();
		banque();
		confirmer(false);
		when(dateMetier.aujourdhui()).thenReturn(JOUR.plusMonths(2));
		assertThat(lire().confirmee().aRevoir()).isEmpty();
		decrire(UsageBien.RESIDENCE_PRINCIPALE, LocalDate.of(2027, 3, 1));
		confirmerLeDossier();
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2027, 3, 2));
		assertThatThrownBy(this::banque).hasMessage(DossiersImmobiliers.DELAI_PASSE);
	}

	@Test
	@DisplayName("Précision 2 : prix de la banque changé ; assurance au tarif normal : elle seule est à revoir, le plan garde ses montants")
	void prixDeLaBanqueConfirmee() {
		planValide();
		banque();
		confirmer(false);
		valeurs.put(TypeBareme.ASSURANCE_IMMO, d("0.36"));
		assertThat(planARevalider()).isEmpty();
		assertThat(plans.consulter(JETON, 1, BANQUE).plan().plan().mensualite()).isEqualByComparingTo("1240.99");
		VueAssurance v = lire();
		assertThat(v.confirmee().aRevoir()).containsExactly("Le prix de l'assurance de la banque a changé.");
		assertThat(v.banque().mensuel()).isEqualByComparingTo("60");
		banque();
		confirmer(false);
		assertThat(lire().confirmee().aRevoir()).isEmpty();
		assertThat(plans.consulter(JETON, 1, BANQUE).plan().plan().mensualite()).isEqualByComparingTo("1250.99");
		assertThat(planARevalider()).isEmpty();
	}

	@Test
	@DisplayName("Précision 2 : sans effet sur un autre assureur ni sur « avec conditions » ; sans assurance confirmée, plan à revalider")
	void prixDeLaBanqueSansEffet() {
		naissance("1987-03-31");
		repond(Decision.AVEC_CONDITIONS, "0.45");
		planValide();
		valeurs.put(TypeBareme.ASSURANCE_IMMO, d("0.36"));
		assertThat(planARevalider()).containsExactly("Les taux ou les frais de la banque ont changé.");
		valeurs.put(TypeBareme.ASSURANCE_IMMO, d("0.30"));
		banque();
		confirmer(false);
		valeurs.put(TypeBareme.ASSURANCE_IMMO, d("0.36"));
		assertThat(planARevalider()).isEmpty();
		assertThat(lire().confirmee().aRevoir()).isEmpty();
		autreConfirmee();
		valeurs.put(TypeBareme.ASSURANCE_IMMO, d("0.40"));
		assertThat(planARevalider()).isEmpty();
		assertThat(lire().confirmee().aRevoir()).isEmpty();
	}

	@Test
	@DisplayName("Précision 3 : nouveau prêt immobilier, accord à revoir tant que la part manque, puis selon le total")
	void nouveauPretImmobilier() {
		planValide("150000", null, null);
		banque();
		confirmer(false);
		pretEnCours("80000", false);
		assertThat(lire().confirmee().aRevoir()).containsExactly("Il manque votre part assurée sur un prêt immobilier en cours.");
		confirmerLeDossier();
		assertThat(lire().pretsEnCours()).singleElement().satisfies(p -> assertThat(p.part()).isNull());
		// À 50 %, l'assurance déjà confirmée est de nouveau valable, sans nouvelle demande.
		VueAssurance v = banque(50);
		assertThat(v.enCours()).isNull();
		assertThat(v.confirmee().aRevoir()).isEmpty();
		repond(Decision.EN_ATTENTE, null);
		v = banque(100);
		assertThat(v.confirmee().aRevoir()).containsExactly("Avec vos prêts immobiliers en cours, votre part assurée dépasse 200 000 €.");
		assertThat(v.enCours().etat()).isEqualTo(Etat.EN_ATTENTE);
	}

	@Test
	@DisplayName("Précision 4 : choix confirmé gardé jusqu'au suivant, choix non confirmé effacé ; question avant d'effacer un contrat")
	void effacementDesChoix() {
		planValide();
		autre(false, fichier());
		Long premier = enBase.get(0).getDocumentId();
		assertThatThrownBy(this::banque).hasMessage(AssurancesEmprunteur.EFFACER_CONTRAT);
		assertThat(lire().enCours().contratEfface()).isTrue();
		banque(true);
		verify(documents).effacerContrat(1, premier);
		assertThat(enBase).hasSize(1);

		autreConfirmee();
		Long confirme = enBase.get(0).getDocumentId();
		VueAssurance v = banque();
		assertThat(v.confirmee().type()).isEqualTo(TypeAssurance.AUTRE);
		assertThat(v.enCours().type()).isEqualTo(TypeAssurance.BANQUE);
		verify(documents, never()).effacerContrat(1, confirme);
		assertThatThrownBy(() -> confirmer(false)).hasMessage(AssurancesEmprunteur.EFFACER_CONTRAT);
		assertThat(dossiers.consulter(JETON, 1).assurance().contratDepose()).isTrue();
		assertThat(confirmer(true).assurance().confirmee().type()).isEqualTo(TypeAssurance.BANQUE);
		verify(documents).effacerContrat(1, confirme);
		assertThat(dossiers.consulter(JETON, 1).assurance().contratDepose()).isFalse();
	}

	@Test
	@DisplayName("Précision 5 : contrat à revoir renvoyé avec le même fichier et les coûts corrigés, ou autre contrat")
	void contratARevoir() {
		planValide();
		autre(false, fichier());
		Long document = enBase.get(0).getDocumentId();
		choisirPlan("25", 0, 5);
		validerPlan();
		long ancien = lire().enCours().numero();
		// Réponse pour l'ancien prêt : visible, jamais confirmable.
		accepterContrat();
		VueChoix c = lire().enCours();
		assertThat(c.etat()).isEqualTo(Etat.ACCEPTEE);
		assertThat(c.aRevoir()).containsExactly("La durée de remboursement a changé.");
		assertThat(c.plan()).isNull();
		assertThatThrownBy(() -> assurances.confirmer(JETON, 1, new ConfirmationAssurance(version(), ancien, null, null, null, null)))
				.hasMessage(AssurancesEmprunteur.A_REVOIR);

		VueAssurance v = assurances.choisirUnAutreAssureur(JETON, 1, new ChoixAutre(version(), "Assur Test", d("9000"), d("2880"), null),
				null).assurance();
		assertThat(v.enCours().numero()).isNotEqualTo(ancien);
		assertThat(v.enCours().cout().mensuel()).isEqualByComparingTo("30");
		assertThat(enBase).singleElement().satisfies(a -> assertThat(a.getDocumentId()).isEqualTo(document));
		verify(documents, never()).effacerContrat(anyLong(), any());
		accepterContrat();
		confirmer(false);

		// Confirmé, puis renvoyé avec le même fichier : il sert aux deux et n'est jamais effacé.
		v = autre(false, null);
		assertThat(v.enCours().contratEfface()).isFalse();
		assertThat(v.confirmee().contratEfface()).isFalse();
		accepterContrat();
		confirmer(false);
		verify(documents, never()).effacerContrat(anyLong(), any());
		assertThat(autre(false, fichier()).enCours().etat()).isEqualTo(Etat.EN_ETUDE);
	}

	@Test
	@DisplayName("Précision 6 : taux d'effort et montants identiques à l'étape 9 et au récapitulatif, assurance et décalage compris")
	void memesMontantsPartout() {
		planValide();
		choisirPlan("20", 24, 5);
		validerPlan();
		autreConfirmee();
		var plan = plans.consulter(JETON, 1, BANQUE).plan();
		var recapitulatif = dossiers.consulter(JETON, 1);
		var situationVue = dossiers.consulterSituation(JETON, 1, BANQUE);
		assertThat(recapitulatif.plan()).isEqualTo(plan.plan());
		assertThat(recapitulatif.assurance().nomAssureur()).isEqualTo("Assur Test");
		assertThat(situationVue.calcul().tauxEffortPct()).isEqualByComparingTo(plan.tauxEffortPct());
		assertThat(situationVue.calcul().mensualite()).isEqualByComparingTo(plan.plan().mensualiteMax());
		// 7 200 € sur 264 mois.
		assertThat(plan.plan().assuranceMensuelle()).isEqualByComparingTo("27.27");
		assertThat(plan.plan().mensualitePendant()).isEqualByComparingTo("677.27");
		assertThat(plan.durees()).anySatisfy(c -> assertThat(c.mensualite()).isEqualByComparingTo(plan.plan().mensualite()));
	}

	@Test
	@DisplayName("Avant le plan : étape fermée, et le récapitulatif garde le calcul d'avant (précision 6)")
	void avantLePlan() {
		dossiers.commencer(JETON, null);
		assertThatThrownBy(this::lire).hasMessage(AssurancesEmprunteur.PLAN_D_ABORD);
		assertThat(dossiers.consulter(JETON, 1).assurance().ouverte()).isFalse();
		assertThat(dossiers.consulter(JETON, 1).plan()).isNull();
	}

	@Test
	@DisplayName("Précision 8 : compte clôturé, lecture seule ; interrupteur désactivé : refusé")
	void compteCloture() {
		planValide();
		banque();
		when(compte.isActif()).thenReturn(false);
		assertThat(lire().lecture()).isEqualTo(DossiersImmobiliers.COMPTE_REQUIS);
		assertThat(lire().enCours().etat()).isEqualTo(Etat.ACCEPTEE);
		for (Runnable action : List.<Runnable>of(this::banque, () -> autre(false, fichier()), () -> confirmer(false),
				() -> assurances.ouvrirLaFiche(JETON, 1))) {
			assertThatThrownBy(action::run).hasMessage(DossiersImmobiliers.COMPTE_REQUIS);
		}
		when(fonctionnalites.etats()).thenReturn(Map.of("demande-credit-immo", false));
		assertThatThrownBy(() -> assurances.consulter(JETON, 1)).hasMessage(DossiersImmobiliers.INDISPONIBLE);
	}

	@Test
	@DisplayName("Deux onglets : une ancienne version ne remplace rien ; montants ou numéro dépassés : confirmation refusée")
	void deuxOnglets() {
		planValide();
		long ancienne = version();
		VueChoix c = banque().enCours();
		for (Runnable onglet : List.<Runnable>of(() -> assurances.choisirLaBanque(JETON, 1, new ChoixBanque(ancienne, null, null)),
				() -> assurances.choisirUnAutreAssureur(JETON, 1, new ChoixAutre(ancienne, "A", d("7200"), d("100"), null), fichier()),
				() -> assurances.confirmer(JETON, 1, new ConfirmationAssurance(ancienne, c.numero(), null, null, null, null)))) {
			assertThatThrownBy(onglet::run).hasMessage(DossiersImmobiliers.VERSION_DEPASSEE)
					.isInstanceOfSatisfying(DemandeRefusee.class, r -> assertThat(r.getStatut().value()).isEqualTo(412));
		}
		assertThat(enBase).hasSize(1);
		assertThatThrownBy(() -> assurances.confirmer(JETON, 1, new ConfirmationAssurance(version(), 999L, null, null, null, null)))
				.hasMessage(AssurancesEmprunteur.PLUS_EN_COURS);
		assertThatThrownBy(() -> assurances.confirmer(JETON, 1,
				new ConfirmationAssurance(version(), c.numero(), d("1"), d("1"), d("1"), null)))
				.hasMessage(AssurancesEmprunteur.AFFICHAGE_DEPASSE);
	}

	@Test
	@DisplayName("Taux du jour absents : assurance visible, rien à changer ; le plan garde son assurance")
	void tauxAbsents() {
		planValide();
		banque();
		confirmer(false);
		when(baremes.trouver(any(), any())).thenReturn(Optional.empty());
		VueAssurance v = lire();
		assertThat(v.lecture()).isEqualTo(DossiersImmobiliers.BAREME_ABSENT);
		assertThat(v.banque()).isNull();
		assertThat(v.confirmee().aRevoir()).isEmpty();
		assertThat(dossiers.consulter(JETON, 1).plan().mensualite()).isEqualByComparingTo("1240.99");
	}

}
