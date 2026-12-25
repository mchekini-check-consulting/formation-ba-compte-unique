package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.BanqueCliente.CompteBanque;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Cout;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.DossierImmobilier.OrigineApport;
import com.example.compteunique.credit.DossiersImmobiliers.Confirmation;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieBien;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieCout;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieFinancement;
import com.example.compteunique.credit.EpargneDeclaree.TypeEpargne;
import com.example.compteunique.credit.PlanFinancement.Contenu;
import com.example.compteunique.credit.PlansFinancement.Choix;
import com.example.compteunique.credit.PlansFinancement.EnsemblePlan;
import com.example.compteunique.credit.PlansFinancement.Validation;
import com.example.compteunique.credit.PlansFinancement.VuePlan;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.credit.SituationDeclaree.Contrat;
import com.example.compteunique.credit.SituationDeclaree.Salaire;
import com.example.compteunique.credit.SituationsDeclarees.CompteUtilise;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCharges;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargne;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargnes;
import com.example.compteunique.credit.SituationsDeclarees.SaisieRevenus;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.patrimoine.TypeProduit;

// CU-605 : règles du plan de financement, avec les vrais services du dossier, de la situation et du calcul ; seule la base
// est simulée. Base réelle : PlanFinancementIT.
class PlansFinancementTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 25);
	private static final Banque SANS_COMPTE = new Banque(List.of(), List.of(), Set.of());

	private final Compte compte = mock(Compte.class);
	private final CompteService comptes = mock(CompteService.class);
	private final DossierImmobilierRepository depots = mock(DossierImmobilierRepository.class);
	private final PlanFinancementRepository depotPlans = mock(PlanFinancementRepository.class);
	private final SituationDeclareeRepository depotSituations = mock(SituationDeclareeRepository.class);
	private final EpargneDeclareeRepository depotEpargnes = mock(EpargneDeclareeRepository.class);
	private final SimulationImmobiliereRepository simulations = mock(SimulationImmobiliereRepository.class);
	private final Baremes baremes = mock(Baremes.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final SituationsDeclarees situations = new SituationsDeclarees(depotSituations, mock(CreditDeclareRepository.class),
			depotEpargnes, mock(SituationFinanciereRepository.class), baremes, dateMetier, d("35"));
	private final FinancementDossier financement = new FinancementDossier(baremes, depotPlans,
			mock(AssuranceEmprunteurRepository.class), situations, mock(DossierRepository.class), dateMetier);
	private final DossiersImmobiliers dossiers = new DossiersImmobiliers(comptes, depots, simulations,
			new SimulateurImmobilier(comptes, baremes, mock(FraisNotaire.class), mock(BudgetCliente.class), simulations,
					dateMetier, fonctionnalites, d("35")),
			situations, financement, dateMetier, fonctionnalites);
	private final PlansFinancement plans = new PlansFinancement(dossiers, depotPlans, situations, financement, dateMetier);

	private final Map<TypeBareme, BigDecimal> valeurs = new EnumMap<>(TypeBareme.class);
	private final SituationDeclaree situation = SituationDeclaree.vide();
	private final List<EpargneDeclaree> epargnes = new ArrayList<>();
	private Banque banque = SANS_COMPTE;

	private static BigDecimal d(String valeur) {
		return valeur == null ? null : new BigDecimal(valeur);
	}

	@BeforeEach
	void contexte() {
		valeurs.putAll(Map.of(TypeBareme.USURE_IMMO_10_A_20_ANS, d("4.68"), TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("5.40"),
				TypeBareme.TAUX_IMMO_10_A_15_ANS, d("3.55"), TypeBareme.TAUX_IMMO_15_A_20_ANS, d("3.80"),
				TypeBareme.TAUX_IMMO_20_A_25_ANS, d("3.90"), TypeBareme.ASSURANCE_IMMO, d("0.30"),
				TypeBareme.FRAIS_DOSSIER_IMMO, d("1000"), TypeBareme.GARANTIE_IMMO, d("1.33"),
				TypeBareme.CAUTION_PART_RENDUE, d("0.70")));
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.isActif()).thenReturn(true);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(dateMetier.maintenant()).thenReturn(JOUR.atTime(10, 0).atZone(DateMetier.PARIS));
		when(fonctionnalites.etats()).thenReturn(Map.of("demande-credit-immo", true));
		when(baremes.trouver(any(), any())).thenAnswer(a -> Optional.of(Map.copyOf(valeurs)));
		when(depotSituations.findById(CLIENTE)).thenReturn(Optional.of(situation));
		when(depotSituations.verrouiller(CLIENTE)).thenReturn(Optional.of(situation));
		when(depotEpargnes.findByCustomerIdOrderById(CLIENTE)).thenAnswer(a -> List.copyOf(epargnes));
		when(depotEpargnes.save(any())).thenAnswer(a -> {
			EpargneDeclaree epargne = a.getArgument(0);
			ReflectionTestUtils.setField(epargne, "id", epargnes.size() + 1L);
			epargnes.add(epargne);
			return epargne;
		});
		when(depots.save(any())).thenAnswer(a -> {
			DossierImmobilier dossier = a.getArgument(0);
			ReflectionTestUtils.setField(dossier, "id", 1L);
			when(depots.verrouiller(anyLong(), eq(CLIENTE))).thenReturn(Optional.of(dossier));
			when(depots.findByIdAndCustomerId(any(), eq(CLIENTE))).thenReturn(Optional.of(dossier));
			when(depots.findByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(List.of(dossier));
			return dossier;
		});
		when(depotPlans.save(any())).thenAnswer(a -> {
			when(depotPlans.findById(1L)).thenReturn(Optional.of(a.getArgument(0)));
			return a.getArgument(0);
		});
	}

	private long version() {
		return dossiers.consulter(JETON, 1).version();
	}

	private void decrire(NatureBien nature, UsageBien usage, String commune) {
		dossiers.decrire(JETON, 1, new SaisieBien(version(), new Bien(Avancement.JE_CHERCHE, nature, usage,
				nature == NatureBien.ANCIEN ? "33" : null, commune, null, null, usage == UsageBien.LOCATION ? d("900") : null, null)));
	}

	private void chiffrer(String prix, String travaux, String agence, String notaire) {
		dossiers.chiffrer(JETON, 1, new SaisieCout(version(), new Cout(d(prix), d(travaux), d(agence), d(notaire), null)));
	}

	private void financer(String apport, String duree) {
		dossiers.financer(JETON, 1, new SaisieFinancement(version(), d(apport), Set.of(OrigineApport.EPARGNE), d(duree)));
	}

	private void confirmer() {
		dossiers.confirmer(JETON, 1, new Confirmation(version(), situation.getVersion(), true), banque);
	}

	private void declarerSalaire(String montant) {
		dossiers.declarerRevenus(JETON, 1, new SaisieRevenus(version(), situation.getVersion(),
				List.of(new Salaire(null, d(montant), Contrat.CDI, LocalDate.of(2019, 9, 2))), null, null, null, null), banque);
	}

	private void declarerEpargne(List<SaisieEpargne> saisies, List<CompteUtilise> utilises) {
		dossiers.declarerEpargne(JETON, 1, new SaisieEpargnes(version(), situation.getVersion(), saisies, utilises, 1, 0), banque);
	}

	/** L'exemple du PO : 250 000 € + 5 000 € + 18 780 €, apport de 73 780 €, prêt de 200 000 €, revenus de 4 500 €. */
	private void dossierConfirme(NatureBien nature, String duree) {
		dossiers.commencer(JETON, null);
		decrire(nature, UsageBien.RESIDENCE_PRINCIPALE, null);
		chiffrer("250000", "0", "5000", "18780");
		financer("73780", duree);
		declarerSalaire("4500");
		dossiers.declarerCharges(JETON, 1, new SaisieCharges(version(), situation.getVersion(), true, List.of(), null, null), banque);
		declarerEpargne(List.of(), List.of());
		confirmer();
	}

	private EnsemblePlan lire() {
		return plans.consulter(JETON, 1, banque);
	}

	private EnsemblePlan choisir(String duree, Integer decalage, Integer jour) {
		return plans.choisir(JETON, 1, new Choix(version(), d(duree), decalage, jour), banque);
	}

	private EnsemblePlan valider() {
		Contenu p = lire().plan().plan();
		return plans.valider(JETON, 1, new Validation(version(), p.mensualite(), p.coutTotal(), p.taegPct()), banque);
	}

	private static Map<String, String> champs(Runnable action) {
		return catchThrowableOfType(SimulationImmoRefusee.class, action::run).getChamps();
	}

	@Test
	@DisplayName("Exemple : coût 273 780 €, prêt 200 000 €, colonnes égales ; 1 000 € et 2 660 € en plus, 77 440 € à prévoir")
	void colonnes() {
		dossierConfirme(NatureBien.ANCIEN, "20");
		Contenu p = lire().plan().plan();
		assertThat(p.coutProjet()).isEqualByComparingTo("273780").isEqualByComparingTo(p.apport().add(p.montant()));
		assertThat(p.montant()).isEqualByComparingTo("200000");
		assertThat(p.fraisDossier()).isEqualByComparingTo("1000");
		assertThat(p.fraisGarantie()).isEqualByComparingTo("2660");
		assertThat(p.aPrevoir()).isEqualByComparingTo("77440");
	}

	@ParameterizedTest
	@CsvSource({ "15, 0, , 1484.68, 70902.40, 4.41, 3.55, 4.68", "20, 0, , 1240.99, 101497.60, 4.58, 3.80, 5.40",
			"25, 0, , 1094.66, 132058.00, 4.63, 3.90, 5.40", "20, 24, 700.00, 1251.45, 120808.00, 4.62, 3.90, 5.40",
			"18, 24, 683.33, 1329.82, 107301.04, 4.54, 3.80, 5.40", "25, 24, 700.00, 1094.66, 148858.00, 4.58, 3.90, 5.40",
			"15, 6, 683.33, 1509.41, 79453.78, 4.64, 3.80, 4.68", "19, 6, 683.33, 1282.97, 100277.14, 4.58, 3.80, 4.68",
			"19, 12, 683.33, 1282.97, 104377.12, 4.56, 3.80, 5.40", "20, 6, 700.00, 1251.45, 108208.00, 4.67, 3.90, 5.40" })
	@DisplayName("Exemples du PO et limites des tranches : mensualités, coût total, TAEG, taux du prêt et taux d'usure")
	void exemples(String duree, int decalage, String pendant, String mensualite, String cout, String taeg, String taux, String usure) {
		dossierConfirme(NatureBien.NEUF, "20");
		Contenu p = choisir(duree, decalage, null).plan().plan();
		if (pendant == null) {
			assertThat(p.mensualitePendant()).isNull();
		} else {
			assertThat(p.mensualitePendant()).isEqualByComparingTo(pendant);
		}
		assertThat(p.mensualite()).isEqualByComparingTo(mensualite);
		assertThat(p.coutTotal()).isEqualByComparingTo(cout);
		assertThat(p.taegPct()).isEqualByComparingTo(taeg);
		assertThat(p.tauxNominalPct()).isEqualByComparingTo(taux);
		assertThat(p.tauxUsurePct()).isEqualByComparingTo(usure);
	}

	@Test
	@DisplayName("Coût du décalage : 19 310,40 € avec un taux plus élevé ; même taux : rien à ajouter ; sans décalage : aucun effet")
	void effetDuDecalage() {
		dossierConfirme(NatureBien.NEUF, "20");
		assertThat(lire().plan().effetDecalage()).isNull();
		var effet = choisir("20", 24, null).plan().effetDecalage();
		assertThat(effet.cout()).isEqualByComparingTo("19310.40");
		assertThat(effet.tauxPlusEleve()).isTrue();
		assertThat(choisir("18", 24, null).plan().effetDecalage().tauxPlusEleve()).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "20, 15 20 25", "12, 10 12 17", "10, 10 15", "25, 20 25", "23, 18 23 25" })
	@DisplayName("Comparaison : 5 ans de moins et de plus, entre 10 et 25 ans, avec le décalage choisi")
	void comparaison(String duree, String attendues) {
		dossierConfirme(NatureBien.NEUF, "20");
		var durees = choisir(duree, 24, null).plan().durees();
		assertThat(durees.stream().map(c -> String.valueOf(c.dureeAns())).toList()).containsExactly(attendues.split(" "));
		assertThat(durees).allSatisfy(c -> assertThat(c.mensualitePendant()).isNotNull());
		assertThat(durees.stream().filter(PlansFinancement.Comparaison::choisie)).singleElement()
				.satisfies(c -> assertThat(c.dureeAns()).isEqualTo(Integer.parseInt(duree)));
	}

	@ParameterizedTest
	@CsvSource({ "224820, 25000, true", "224845, 24975, false", "249820, 0, false" })
	@DisplayName("Bien ancien, coût de 250 000 € : décalage possible à 10 % de travaux, pas à 9,99 %")
	void dixPourCentDeTravaux(String prix, String travaux, boolean possible) {
		dossierConfirme(NatureBien.ANCIEN, "20");
		chiffrer(prix, travaux, "0", "180");
		financer("50000", "20");
		confirmer();
		assertThat(lire().plan().plan().coutProjet()).isEqualByComparingTo(d(prix).add(d(travaux)).add(d("180")));
		assertThat(lire().plan().decalagePossible()).isEqualTo(possible);
		if (possible) {
			assertThat(choisir("20", 24, null).plan().plan().decalageMois()).isEqualTo(24);
		} else {
			assertThat(champs(() -> choisir("20", 24, null))).containsEntry("decalageMois", PlansFinancement.DECALAGE_IMPOSSIBLE);
		}
	}

	@Test
	@DisplayName("Choix refusés : durée hors limites ou non entière, décalage et jour hors liste ; rien n'est changé")
	void choixRefuses() {
		dossierConfirme(NatureBien.NEUF, "20");
		for (String duree : new String[] { "9", "26", "12.5", null }) {
			assertThat(champs(() -> choisir(duree, 0, 5))).containsOnlyKeys("dureeAns");
		}
		assertThat(champs(() -> choisir("20", 7, 6))).containsOnlyKeys("decalageMois", "jourPrelevement");
		assertThat(champs(() -> choisir("20", null, null))).containsOnlyKeys("decalageMois");
		assertThat(lire().plan().plan().dureeAns()).isEqualTo(20);
	}

	@Test
	@DisplayName("Durée de 20 à 25 ans dans le plan : l'étape 3 montre 25 ans, la confirmation reste valable, le plan est à valider")
	void dureeChangeeDansLePlan() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		valider();
		long avant = version();
		EnsemblePlan e = choisir("25", 0, 5);
		assertThat(e.dossier().dureeAns()).isEqualTo(25);
		assertThat(e.dossier().version()).isEqualTo(avant + 1);
		assertThat(e.dossier().confirmeLe()).isNotNull();
		assertThat(e.dossier().confirmationARefaire()).isFalse();
		assertThat(e.plan().valide().aRevalider()).containsExactly("La durée de remboursement a changé.");
		assertThat(e.plan().valide().contenu().dureeAns()).isEqualTo(20);
		assertThat(valider().plan().valide().aRevalider()).isEmpty();
	}

	@Test
	@DisplayName("Deux onglets : après un changement de durée, l'ancienne version est refusée partout et n'écrase rien")
	void deuxOnglets() {
		dossierConfirme(NatureBien.NEUF, "20");
		long ancienne = version();
		choisir("25", 0, 5);
		for (Runnable ancienOnglet : List.<Runnable>of(
				() -> plans.choisir(JETON, 1, new Choix(ancienne, d("15"), 0, 10), banque),
				() -> plans.valider(JETON, 1, new Validation(ancienne, d("1"), d("1"), d("1")), banque),
				() -> dossiers.financer(JETON, 1, new SaisieFinancement(ancienne, d("0"), Set.of(), d("15"))),
				() -> dossiers.confirmer(JETON, 1, new Confirmation(ancienne, situation.getVersion(), true), banque))) {
			assertThatThrownBy(ancienOnglet::run).hasMessage(DossiersImmobiliers.VERSION_DEPASSEE)
					.isInstanceOfSatisfying(DemandeRefusee.class, r -> assertThat(r.getStatut().value()).isEqualTo(412));
		}
		assertThat(lire().dossier().dureeAns()).isEqualTo(25);
		assertThat(lire().plan().plan().jourPrelevement()).isEqualTo(5);
	}

	@Test
	@DisplayName("Confirmation à refaire (projet ou situation) : plan lisible, ni changé ni validé, et jamais reconfirmé par ce moyen")
	void confirmationARefaire() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		for (Runnable changement : List.<Runnable>of(() -> chiffrer("250000", "0", "5000", "18780"), () -> declarerSalaire("4600"))) {
			confirmer();
			changement.run();
			assertThat(lire().plan().lecture()).isEqualTo(PlansFinancement.CONFIRMATION_A_REFAIRE);
			assertThat(lire().plan().plan()).isNotNull();
			assertThatThrownBy(() -> choisir("25", 0, 5)).hasMessage(PlansFinancement.CONFIRMATION_A_REFAIRE);
			assertThatThrownBy(this::valider).hasMessage(PlansFinancement.CONFIRMATION_A_REFAIRE);
			// Même appelée directement, l'entité ne rend pas valable une confirmation à refaire.
			DossierImmobilier dossier = depots.verrouiller(1L, CLIENTE).orElseThrow();
			dossier.modifierLePlan(dateMetier.maintenant().toOffsetDateTime());
			assertThat(lire().dossier().confirmeLe()).isNull();
			assertThat(lire().dossier().confirmationARefaire()).isTrue();
		}
	}

	@Test
	@DisplayName("Jamais confirmé : le plan n'est pas ouvert")
	void jamaisConfirme() {
		dossiers.commencer(JETON, null);
		assertThatThrownBy(this::lire).hasMessage(PlansFinancement.A_CONFIRMER);
		assertThatThrownBy(() -> choisir("20", 0, 5)).hasMessage(PlansFinancement.A_CONFIRMER);
	}

	@Test
	@DisplayName("Validation : jour obligatoire, date et taux enregistrés, effacement repoussé de 6 mois")
	void validation() {
		dossierConfirme(NatureBien.NEUF, "20");
		assertThat(champs(this::valider)).containsOnly(Map.entry("jourPrelevement", PlansFinancement.JOUR));
		verify(depotPlans, never()).save(any());
		choisir("20", 24, 15);
		when(dateMetier.maintenant()).thenReturn(LocalDate.of(2027, 2, 10).atTime(9, 0).atZone(DateMetier.PARIS));
		EnsemblePlan e = valider();
		assertThat(e.dossier().effaceLe()).isEqualTo("2027-08-10");
		assertThat(e.dossier().confirmeLe()).isNotNull();
		assertThat(e.plan().valide().le()).isEqualTo("2027-02-10T09:00:00+01:00");
		assertThat(e.plan().valide().aRevalider()).isEmpty();
		assertThat(e.plan().valide().contenu()).isEqualTo(e.plan().plan());
		assertThat(e.plan().valide().contenu().garantiePct()).isEqualByComparingTo("1.33");
	}

	@Test
	@DisplayName("Taux changés entre l'affichage et la validation : refusée, jamais de plan validé sans avoir été vu")
	void affichageDepasse() {
		dossierConfirme(NatureBien.NEUF, "20");
		Contenu vu = choisir("20", 0, 5).plan().plan();
		valeurs.put(TypeBareme.TAUX_IMMO_15_A_20_ANS, d("3.70"));
		assertThatThrownBy(() -> plans.valider(JETON, 1, new Validation(version(), vu.mensualite(), vu.coutTotal(), vu.taegPct()),
				banque)).hasMessage(PlansFinancement.AFFICHAGE_DEPASSE);
		assertThatThrownBy(() -> plans.valider(JETON, 1, new Validation(version(), null, null, null), banque))
				.hasMessage(PlansFinancement.AFFICHAGE_DEPASSE);
		verify(depotPlans, never()).save(any());
	}

	@Test
	@DisplayName("Prix changé après la validation : confirmation à refaire, puis plan à valider de nouveau ; l'ancien reste affiché")
	void prixChange() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		valider();
		chiffrer("260000", "0", "5000", "18780");
		assertThat(lire().dossier().confirmationARefaire()).isTrue();
		confirmer();
		VuePlan p = lire().plan();
		assertThat(p.lecture()).isNull();
		assertThat(p.valide().aRevalider()).containsExactly("Les coûts de votre projet ont changé.");
		assertThat(p.valide().contenu().prix()).isEqualByComparingTo("250000");
		assertThat(p.plan().prix()).isEqualByComparingTo("260000");
		assertThat(valider().plan().valide().aRevalider()).isEmpty();
	}

	@Test
	@DisplayName("Type de bien, usage, apport, jour et décalage changés : à valider de nouveau ; commune et revenus : non")
	void autresChangements() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		valider();
		decrire(NatureBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE, "Bordeaux");
		declarerSalaire("4600");
		assertThat(lire().plan().valide().aRevalider()).isEmpty();
		decrire(NatureBien.SUR_PLAN, UsageBien.RESIDENCE_PRINCIPALE, "Bordeaux");
		assertThat(lire().plan().valide().aRevalider()).containsExactly("Le type de bien ou son usage a changé.");
		decrire(NatureBien.NEUF, UsageBien.RESIDENCE_SECONDAIRE, "Bordeaux");
		assertThat(lire().plan().valide().aRevalider()).containsExactly("Le type de bien ou son usage a changé.");
		decrire(NatureBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE, "Bordeaux");
		financer("70000", "20");
		assertThat(lire().plan().valide().aRevalider()).containsExactly("Votre apport a changé.");
		financer("73780", "20");
		confirmer();
		// Le taux du prêt monte avec la durée totale : ce n'est pas un changement des taux de la banque.
		assertThat(choisir("20", 24, 10).plan().valide().aRevalider()).containsExactly("Le début de remboursement a changé.",
				"Le jour de prélèvement a changé.");
	}

	@Test
	@DisplayName("Taux du prêt, assurance, frais de dossier ou garantie changés : à valider de nouveau, avec la raison")
	void tauxChanges() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		valider();
		Map<TypeBareme, BigDecimal> avant = Map.copyOf(valeurs);
		Map.of(TypeBareme.TAUX_IMMO_15_A_20_ANS, "3.70", TypeBareme.ASSURANCE_IMMO, "0.31", TypeBareme.FRAIS_DOSSIER_IMMO, "900",
				TypeBareme.GARANTIE_IMMO, "1.34").forEach((type, valeur) -> {
					valeurs.put(type, d(valeur));
					assertThat(lire().plan().valide().aRevalider()).as(type.name())
							.containsExactly("Les taux ou les frais de la banque ont changé.");
					valeurs.putAll(avant);
				});
		// Tranche d'une autre durée : ce plan ne change pas.
		valeurs.put(TypeBareme.TAUX_IMMO_20_A_25_ANS, d("4.10"));
		assertThat(lire().plan().valide().aRevalider()).isEmpty();
	}

	@Test
	@DisplayName("Taux d'usure : à revalider seulement si le prêt qui le respectait passe au-dessus ; l'écran montre celui du jour")
	void tauxUsure() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		valider();
		valeurs.put(TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("4.58"));
		assertThat(lire().plan().valide().aRevalider()).isEmpty();
		assertThat(lire().plan().messageUsure()).isNull();
		assertThat(lire().plan().plan().tauxUsurePct()).isEqualByComparingTo("4.58");
		valeurs.put(TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("4.57"));
		assertThat(lire().plan().valide().aRevalider()).singleElement().asString().contains("taux d'usure a baissé");
		assertThat(lire().plan().messageUsure()).contains("4,58 %", "4,57 %", "Vous pouvez valider ce plan. La banque étudiera votre dossier.");

		// Validé au-dessus du taux d'usure ; quand il passe en dessous, le message disparaît sans nouvelle validation.
		assertThat(valider().plan().valide().aRevalider()).isEmpty();
		valeurs.put(TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("5.10"));
		assertThat(lire().plan().valide().aRevalider()).isEmpty();
		assertThat(lire().plan().messageUsure()).isNull();
	}

	@Test
	@DisplayName("Taux du jour absents : aucun calcul, choix ni validation ; un plan validé reste « Validé » et visible")
	void tauxAbsents() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 24, 5);
		Contenu vu = valider().plan().plan();
		when(baremes.trouver(any(), any())).thenReturn(Optional.empty());
		VuePlan p = lire().plan();
		assertThat(p.plan()).isNull();
		assertThat(p.durees()).isEmpty();
		assertThat(p.indisponible()).isEqualTo(DossiersImmobiliers.BAREME_ABSENT);
		assertThat(p.valide().contenu()).isEqualTo(vu);
		assertThat(p.valide().aRevalider()).isEmpty();
		assertThat(p.tauxEffortPct()).isEqualByComparingTo("27.81");
		assertThatThrownBy(() -> choisir("25", 0, 5)).hasMessage(DossiersImmobiliers.BAREME_ABSENT);
		assertThatThrownBy(() -> plans.valider(JETON, 1, new Validation(version(), vu.mensualite(), vu.coutTotal(), vu.taegPct()),
				banque)).hasMessage(DossiersImmobiliers.BAREME_ABSENT);
	}

	@Test
	@DisplayName("Taux d'effort avec la mensualité la plus élevée : 27,81 % ; au-delà de 35 % : message, validation possible")
	void tauxEffort() {
		dossierConfirme(NatureBien.NEUF, "20");
		VuePlan p = choisir("20", 24, 5).plan();
		assertThat(p.tauxEffortPct()).isEqualByComparingTo("27.81");
		assertThat(p.messageEffort()).isNull();
		declarerSalaire("3000");
		confirmer();
		p = valider().plan();
		assertThat(p.messageEffort()).contains("41,72 %", "35 %", "Vous pouvez valider ce plan. La banque étudiera votre dossier.")
				.doesNotContainIgnoringCase("refus").doesNotContainIgnoringCase("accept");
		assertThat(p.valide().aRevalider()).isEmpty();
	}

	@Test
	@DisplayName("Décalage choisi, puis projet qui ne le permet plus : il est retiré et signalé, le récapitulatif ne le cite plus")
	void decalageRetire() {
		dossierConfirme(NatureBien.NEUF, "20");
		assertThat(choisir("20", 24, 5).dossier().decalageMois()).isEqualTo(24);
		valider();
		decrire(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE, null);
		confirmer();
		EnsemblePlan e = lire();
		assertThat(e.plan().decalageRetire()).isEqualTo(24);
		assertThat(e.plan().plan().decalageMois()).isZero();
		assertThat(e.dossier().decalageMois()).isZero();
		assertThat(e.plan().valide().aRevalider()).contains("Le début de remboursement a changé.");
		assertThat(choisir("20", 0, 5).plan().decalageRetire()).isZero();
	}

	@Test
	@DisplayName("Projet redevenu incomplet : le plan validé reste visible, le plan du jour dit pourquoi il manque")
	void projetIncomplet() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		valider();
		DossierImmobilier dossier = depots.verrouiller(1L, CLIENTE).orElseThrow();
		dossier.chiffrer(dossier.getCout().avecNotaire(null), dossier.getFraisNotaireOrigine());
		VuePlan p = lire().plan();
		assertThat(p.indisponible()).isEqualTo(DossiersImmobiliers.PROJET_INCOMPLET);
		assertThat(p.valide().aRevalider()).containsExactly("Les coûts de votre projet ont changé.");
	}

	@ParameterizedTest
	@CsvSource({ "0, 0, 0, false", "5000, 0, 0, true", "4999.99, 0, 0, false", "5000, 1000, 0, true", "0, 1000, 0, false",
			"5000, 0, 1, false" })
	@DisplayName("Épargne de secours : message s'il ne reste aucune épargne ; le compte courant n'est pas une réserve")
	void epargne(String livret, String courant, String resteAilleurs, boolean message) {
		banque = new Banque(List.of(new CompteBanque("LIVRET_A:1", TypeProduit.LIVRET_A, "1", d("5000")),
				new CompteBanque("COMPTE_COURANT:2", TypeProduit.COMPTE_COURANT, "2", d("1000"))), List.of(), Set.of());
		dossierConfirme(NatureBien.NEUF, "20");
		List<SaisieEpargne> ailleurs = d(resteAilleurs).signum() == 0 ? List.of()
				: List.of(new SaisieEpargne(null, TypeEpargne.LIVRET, d("100"), d("99")));
		declarerEpargne(ailleurs, List.of(new CompteUtilise("LIVRET_A:1", d(livret)), new CompteUtilise("COMPTE_COURANT:2", d(courant))));
		confirmer();
		assertThat(lire().plan().messageEpargne()).isEqualTo(message ? PlansFinancement.TOUTE_EPARGNE : null);
		banque = new Banque(banque.comptes(), List.of(), Set.of(TypeProduit.AV));
		assertThat(lire().plan().messageEpargne()).isNull();
	}

	@Test
	@DisplayName("Sans épargne, seul de l'argent du compte courant sert au projet : message")
	void compteCourantSeul() {
		banque = new Banque(List.of(new CompteBanque("COMPTE_COURANT:2", TypeProduit.COMPTE_COURANT, "2", d("1000"))), List.of(), Set.of());
		dossierConfirme(NatureBien.NEUF, "20");
		assertThat(lire().plan().messageEpargne()).isNull();
		declarerEpargne(List.of(), List.of(new CompteUtilise("COMPTE_COURANT:2", d("10"))));
		assertThat(lire().plan().messageEpargne()).isEqualTo(PlansFinancement.TOUTE_EPARGNE);
	}

	@Test
	@DisplayName("Étape 3, 26 ou 27 ans : début décalé à choisir dans le plan s'il est possible ; sinon, limite de 25 ans")
	void dureeDecaleeALEtape3() {
		dossierConfirme(NatureBien.NEUF, "20");
		for (String duree : List.of("26", "27")) {
			assertThat(champs(() -> financer("73780", duree))).containsOnly(Map.entry("dureeAns", "La durée de remboursement est "
					+ "limitée à 25 ans. Un début décalé se choisit à l'étape Mon plan de financement."));
		}
		assertThat(champs(() -> financer("73780", "28"))).containsOnly(Map.entry("dureeAns", SimulateurImmobilier.DUREE_MAX));
		decrire(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE, null);
		assertThat(champs(() -> financer("73780", "26"))).containsOnly(Map.entry("dureeAns", SimulateurImmobilier.DUREE_MAX));
	}

	@Test
	@DisplayName("Compte clôturé : lecture seulement ; interrupteur désactivé : tout est refusé")
	void clotureEtInterrupteur() {
		dossierConfirme(NatureBien.NEUF, "20");
		choisir("20", 0, 5);
		when(compte.isActif()).thenReturn(false);
		assertThat(lire().plan().lecture()).isEqualTo(DossiersImmobiliers.COMPTE_REQUIS);
		assertThat(lire().plan().plan()).isNotNull();
		assertThatThrownBy(() -> choisir("25", 0, 5)).hasMessage(DossiersImmobiliers.COMPTE_REQUIS);
		assertThatThrownBy(this::valider).hasMessage(DossiersImmobiliers.COMPTE_REQUIS);

		when(fonctionnalites.etats()).thenReturn(Map.of("demande-credit-immo", false));
		for (Runnable demande : List.<Runnable>of(this::lire, () -> plans.choisir(JETON, 1, new Choix(1L, d("20"), 0, 5), banque),
				() -> plans.valider(JETON, 1, new Validation(1L, null, null, null), banque))) {
			assertThatThrownBy(demande::run).hasMessage(DossiersImmobiliers.INDISPONIBLE);
		}
	}

}
