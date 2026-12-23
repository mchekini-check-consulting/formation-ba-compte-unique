package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.SimulateurImmobilier.Charges;
import com.example.compteunique.credit.SimulateurImmobilier.Demande;
import com.example.compteunique.credit.SimulateurImmobilier.NatureLogement;
import com.example.compteunique.credit.SimulateurImmobilier.Projet;
import com.example.compteunique.credit.SimulateurImmobilier.Resultat;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.TypeBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-589 : exemples et précisions du PO (23/12/2026), avec les barèmes du 4e trimestre 2026.
class SimulateurImmobilierTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final Map<TypeBareme, BigDecimal> BAREMES = Map.of(TypeBareme.USURE_IMMO_10_A_20_ANS, d("4.68"),
			TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("5.40"), TypeBareme.TAUX_IMMO_10_A_15_ANS, d("3.55"),
			TypeBareme.TAUX_IMMO_15_A_20_ANS, d("3.80"), TypeBareme.TAUX_IMMO_20_A_25_ANS, d("3.90"),
			TypeBareme.ASSURANCE_IMMO, d("0.30"), TypeBareme.FRAIS_DOSSIER_IMMO, d("1000"), TypeBareme.GARANTIE_IMMO,
			d("1.33"));

	private final CompteService comptes = mock(CompteService.class);
	private final Baremes baremes = mock(Baremes.class);
	private final BudgetCliente budgets = mock(BudgetCliente.class);
	private final SimulationImmobiliereRepository simulations = mock(SimulationImmobiliereRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final SimulateurImmobilier simulateur = new SimulateurImmobilier(comptes, baremes, budgets, simulations,
			dateMetier, fonctionnalites, d("35"));

	private static BigDecimal d(String valeur) {
		return new BigDecimal(valeur);
	}

	@BeforeEach
	void contexte() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(baremes.exiger(PretImmobilier.TYPES)).thenReturn(BAREMES);
		when(budgets.budget(CLIENTE)).thenReturn(Optional.empty());
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 23, 10, 0, 0, 0, DateMetier.PARIS));
		when(fonctionnalites.etats()).thenReturn(Map.of("simulateur-credit-immo", true));
	}

	private static Demande pret(String montant, String duree, UsageBien usage, Charges charges) {
		return new Demande(new Projet(TypeBien.ANCIEN, usage, d(montant), null, BigDecimal.ZERO, null), d(duree), charges);
	}

	private static Demande pret(String montant, String duree) {
		return pret(montant, duree, UsageBien.RESIDENCE_PRINCIPALE, null);
	}

	private static Charges charges(String revenus, String credits, String logement, NatureLogement nature) {
		return new Charges(d(revenus), d(credits), logement == null ? null : d(logement), nature);
	}

	private Map<String, String> champsRefuses(Demande demande) {
		return catchThrowableOfType(SimulationImmoRefusee.class, () -> simulateur.simuler(demande)).getChamps();
	}

	private Map<String, String> champsRefuses(TypeBien bien, String prix, String travaux, String frais, String duree) {
		return champsRefuses(new Demande(new Projet(bien, UsageBien.RESIDENCE_PRINCIPALE, d(prix), d(travaux), d(frais),
				null), d(duree), null));
	}

	@Test
	@DisplayName("200 000 € sur 20 ans : 1 240,99 € dont 50 € d'assurance, TAEG 4,58 %, coût total 101 497,60 € détaillé")
	void exempleDuTicket() {
		Resultat r = simulateur.simuler(pret("200000", "20"));

		assertThat(r.mensualite()).isEqualByComparingTo("1240.99");
		assertThat(r.assuranceMensuelle()).isEqualByComparingTo("50.00");
		assertThat(r.taegPct()).isEqualByComparingTo("4.58");
		assertThat(r.coutTotal()).isEqualByComparingTo("101497.60");
		assertThat(r.coutInterets()).isEqualByComparingTo("85837.60");
		assertThat(r.coutAssurance()).isEqualByComparingTo("12000");
		assertThat(r.fraisDossier().add(r.fraisGarantie())).isEqualByComparingTo("3660");
		assertThat(r.tauxUsurePct()).isEqualByComparingTo("5.40");
		assertThat(r.tauxEffortPct()).isNull();
		assertThat(r.alerteEffort()).isNull();
		verify(simulations, never()).save(any());
		verifyNoInteractions(comptes, budgets);
	}

	@Test
	@DisplayName("Montant du prêt = prix + travaux + frais - apport")
	void montantDuPret() {
		Resultat r = simulateur.simuler(new Demande(new Projet(TypeBien.ANCIEN, UsageBien.LOCATION, d("210000"),
				d("15000"), d("16500.50"), d("41500.50")), d("20"), null));

		assertThat(r.montant()).isEqualByComparingTo("200000");
	}

	@ParameterizedTest
	@CsvSource({ "200000, 19, 4.60, 4.68", "100000, 10, 4.68, 4.68", "99000, 10, 4.68, 4.68", "120000, 15, 4.47, 4.68" })
	@DisplayName("Proposé : TAEG inférieur ou égal au taux d'usure de la durée")
	void proposes(String montant, String duree, BigDecimal taeg, BigDecimal usure) {
		Resultat r = simulateur.simuler(pret(montant, duree));

		assertThat(r.taegPct()).isEqualByComparingTo(taeg);
		assertThat(r.tauxUsurePct()).isEqualByComparingTo(usure);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "50000 | 10 | 4,91 | 15 ans, ou de 20 à 25 ans", "98000 | 10 | 4,69 | *",
			"120000 | 16 | 4,70 | *" })
	@DisplayName("Non proposé : durées possibles seulement, jamais un apport plus faible ; la cliente n'a rien d'enregistré")
	void nonProposes(String montant, String duree, String taeg, String durees) {
		assertThatThrownBy(() -> simulateur.simulerPourLaCliente(JETON, pret(montant, duree)))
				.isInstanceOfSatisfying(SimulationImmoRefusee.class, refus -> {
					assertThat(refus.getChamps()).isEmpty();
					assertThat(refus.getMessage())
							.startsWith("Ce prêt ne peut pas être proposé : son TAEG (" + taeg
									+ " %) dépasse le taux d'usure (4,68 %). Durées possibles pour ce montant : ")
							.endsWith(" Une durée plus longue augmente le coût total.").doesNotContain("apport");
					if (!"*".equals(durees)) {
						assertThat(refus.getMessage()).contains("pour ce montant : " + durees + ". Une durée");
					}
				});
		verify(simulations, never()).save(any());
	}

	@Test
	@DisplayName("Seules des durées plus courtes passent : pas de phrase sur le coût ; aucune durée : message dédié")
	void dureesPlusCourtesOuAucune() {
		var baremesCourts = new java.util.EnumMap<>(BAREMES);
		baremesCourts.put(TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("4.00"));
		when(baremes.exiger(PretImmobilier.TYPES)).thenReturn(baremesCourts);
		assertThatThrownBy(() -> simulateur.simuler(pret("50000", "20"))).hasMessageEndingWith("pour ce montant : 15 ans.");

		baremesCourts.put(TypeBareme.USURE_IMMO_10_A_20_ANS, d("4.00"));
		assertThatThrownBy(() -> simulateur.simuler(pret("50000", "20")))
				.hasMessageEndingWith("(4,00 %). Aucune durée ne permet de proposer ce prêt aujourd'hui.");
	}

	@Test
	@DisplayName("Taux d'effort : 32,02 % avec 4 500 €, sans alerte ; 36,95 % avec 3 900 €, avec les solutions")
	void tauxEffort() {
		Resultat sous = simulateur.simuler(
				pret("200000", "20", UsageBien.RESIDENCE_PRINCIPALE, charges("4500", "200", null, null)));
		assertThat(sous.tauxEffortPct()).isEqualByComparingTo("32.02");
		assertThat(sous.alerteEffort()).isNull();

		Resultat dessus = simulateur.simuler(
				pret("200000", "20", UsageBien.RESIDENCE_PRINCIPALE, charges("3900", "200", null, null)));
		assertThat(dessus.tauxEffortPct()).isEqualByComparingTo("36.95");
		assertThat(dessus.alerteEffort()).isEqualTo("Votre taux d'effort dépasse 35 %. Pour revenir à 35 % ou moins, vous "
				+ "pouvez allonger la durée (de 23 à 25 ans) ou augmenter votre apport de 13 000 €. Une durée plus longue "
				+ "augmente le coût total.");
	}

	@Test
	@DisplayName("Résidence secondaire : le loyer de 800 € est compté, 49,80 %")
	void residenceSecondaire() {
		Resultat r = simulateur.simuler(pret("200000", "20", UsageBien.RESIDENCE_SECONDAIRE,
				charges("4500", "200", "800", NatureLogement.LOYER)));

		assertThat(r.tauxEffortPct()).isEqualByComparingTo("49.80");
	}

	@ParameterizedTest
	@CsvSource({ "RESIDENCE_PRINCIPALE, LOYER, 32.02", "RESIDENCE_PRINCIPALE, PRET_SOLDE, 32.02",
			"RESIDENCE_PRINCIPALE, PRET_GARDE, 49.80", "RESIDENCE_SECONDAIRE, PRET_GARDE, 49.80",
			"RESIDENCE_SECONDAIRE, PRET_SOLDE, 32.02", "LOCATION, LOYER, 49.80", "LOCATION, PRET_SOLDE, 32.02",
			"LOCATION, , ", "RESIDENCE_PRINCIPALE, , " })
	@DisplayName("800 € de logement : loyer, prêt gardé, prêt soldé selon l'usage ; sans réponse, à calculer")
	void natureDuLogement(UsageBien usage, NatureLogement nature, BigDecimal attendu) {
		Resultat r = simulateur.simuler(pret("200000", "20", usage, charges("4500", "200", "800", nature)));

		if (attendu == null) {
			assertThat(r.tauxEffortPct()).isNull();
		} else {
			assertThat(r.tauxEffortPct()).isEqualByComparingTo(attendu);
		}
	}

	@Test
	@DisplayName("35 % exactement : le seuil n'est pas dépassé ; un centime de charges de plus au-delà de l'arrondi : dépassé")
	void trenteCinqPourCentExactement() {
		// (1 240,99 + 509,01) / 5 000 = 35,00 %
		assertThat(simulateur.simuler(pret("200000", "20", UsageBien.LOCATION, charges("5000", "509.01", null, null)))
				.alerteEffort()).isNull();
		assertThat(simulateur.simuler(pret("200000", "20", UsageBien.LOCATION, charges("5000", "509.51", null, null)))
				.alerteEffort()).startsWith("Votre taux d'effort dépasse 35 %.");
	}

	@Test
	@DisplayName("120 000 € sur 15 ans au-delà de 35 % : 16 ans n'est jamais suggéré (TAEG au-dessus de l'usure)")
	void dureeInterditeJamaisSuggeree() {
		Resultat r = simulateur.simuler(pret("120000", "15", UsageBien.LOCATION, charges("2500", "0", null, null)));

		assertThat(r.tauxEffortPct()).isGreaterThan(d("35"));
		assertThat(r.alerteEffort()).contains("allonger la durée (de 17 à 25 ans)").doesNotContain("16");
	}

	@Test
	@DisplayName("Aucune solution valable : seul le dépassement est affiché")
	void aucuneSolution() {
		Resultat charges = simulateur.simuler(pret("200000", "25", UsageBien.LOCATION, charges("2000", "900", null, null)));
		assertThat(charges.alerteEffort()).isEqualTo("Votre taux d'effort dépasse 35 %.");
		// 100 000 € sur 10 ans : avec plus d'apport, le TAEG dépasserait l'usure ; aucune durée ne suffit.
		Resultat apport = simulateur.simuler(pret("100000", "10", UsageBien.LOCATION, charges("1500", "0", null, null)));
		assertThat(apport.alerteEffort()).isEqualTo("Votre taux d'effort dépasse 35 %.");
		// 25 ans : seul l'apport est proposé.
		Resultat vingtCinq = simulateur.simuler(pret("200000", "25", UsageBien.LOCATION, charges("3000", "0", null, null)));
		assertThat(vingtCinq.alerteEffort()).contains("vous pouvez augmenter votre apport de ")
				.doesNotContain("durée");
	}

	@Test
	@DisplayName("Seule une durée plus longue convient : l'apport n'est pas proposé")
	void seulementLaDuree() {
		Resultat r = simulateur.simuler(pret("100000", "10", UsageBien.LOCATION, charges("2800", "0", null, null)));

		assertThat(r.alerteEffort()).contains("allonger la durée (").doesNotContain("apport");
	}

	@Test
	@DisplayName("Durée vide, non entière, négative ou de moins de 10 ans : erreur sur le champ, sans calcul")
	void dureeInvalide() {
		assertThat(champsRefuses(new Demande(pret("200000", "20").projet(), null, null)))
				.containsExactly(Map.entry("dureeAns", "Indiquez une durée en années entières, de 10 à 25 ans"));
		for (String duree : new String[] { "20.5", "-20", "0" }) {
			assertThat(champsRefuses(pret("200000", duree)))
					.containsExactly(Map.entry("dureeAns", "Indiquez une durée en années entières, de 10 à 25 ans"));
		}
		assertThat(champsRefuses(pret("200000", "9")))
				.containsExactly(Map.entry("dureeAns", "La durée doit être de 10 ans au moins"));
	}

	@ParameterizedTest
	@CsvSource({ "ANCIEN, 200000, 0, 0, 26, false", "NEUF, 200000, 0, 0, 26, true", "CONSTRUCTION, 200000, 0, 0, 27, true",
			"NEUF, 200000, 0, 0, 28, false", "ANCIEN, 180000, 20000, 0, 27, true", "ANCIEN, 180000, 20000, 1, 27, false",
			"ANCIEN, 180001, 19999, 0, 26, false" })
	@DisplayName("Au-delà de 25 ans : 26 ou 27 ans annoncés pour le neuf, la construction ou 10 % de travaux sur le coût total")
	void dureeAuDelaDe25Ans(TypeBien bien, String prix, String travaux, String frais, String duree, boolean decalee) {
		assertThat(champsRefuses(bien, prix, travaux, frais, duree)).containsExactly(Map.entry("dureeAns", decalee
				? "Cette durée demande un début de remboursement décalé, bientôt disponible."
				: "La durée est limitée à 25 ans"));
	}

	@Test
	@DisplayName("Montant : limites comprises ; apport qui couvre tout ; champs obligatoires et montants invalides")
	void saisieRefusee() {
		assertThat(simulateur.simuler(pret("50000", "15")).montant()).isEqualByComparingTo("50000");
		assertThat(simulateur.simuler(pret("1500000", "20")).montant()).isEqualByComparingTo("1500000");
		for (String montant : new String[] { "49999.99", "1500000.01" }) {
			assertThat(champsRefuses(pret(montant, "20"))).containsExactly(
					Map.entry("montant", "Le montant du prêt doit être compris entre 50 000 € et 1 500 000 €."));
		}
		assertThat(champsRefuses(new Demande(new Projet(TypeBien.NEUF, UsageBien.LOCATION, d("200000"), null,
				BigDecimal.ZERO, d("200000")), d("20"), null))).containsExactly(Map.entry("apport",
						"Votre apport couvre tout votre projet : aucun prêt n'est nécessaire."));
		assertThat(champsRefuses(null)).containsOnlyKeys("typeBien", "usage", "prix", "frais", "dureeAns");
		assertThat(champsRefuses(new Demande(new Projet(TypeBien.NEUF, UsageBien.LOCATION, d("1.234"), d("-1"),
				d("100000001"), d("-5")), d("20"), charges("0", "-1", "-1", null)))).containsOnlyKeys("prix", "travaux",
						"frais", "apport", "revenus", "creditsGardes", "logement");
		assertThat(champsRefuses(pret("200000", "20", UsageBien.LOCATION, new Charges(d("1.234"), null, null, null))))
				.containsOnlyKeys("revenus");
	}

	@Test
	@DisplayName("Montant illisible (envoyé négatif par l'écran) et durée non entière : les deux erreurs, sans calcul")
	void plusieursErreurs() {
		assertThat(champsRefuses(pret("-1", "15.5"))).containsOnlyKeys("prix", "dureeAns");
		assertThat(champsRefuses(new Demande(new Projet(TypeBien.NEUF, UsageBien.LOCATION, d("-1"), null, BigDecimal.ZERO,
				null), d("26"), null))).containsEntry("dureeAns", SimulateurImmobilier.DUREE_DECALEE);
	}

	@Test
	@DisplayName("Sans revenus : taux d'effort à calculer, jamais 0 %")
	void sansRevenus() {
		assertThat(simulateur.simuler(pret("200000", "20", UsageBien.LOCATION, new Charges(null, d("200"), null, null)))
				.tauxEffortPct()).isNull();
		assertThat(simulateur.simuler(pret("200000", "20", UsageBien.LOCATION, new Charges(d("4500"), null, null, null)))
				.tauxEffortPct()).isEqualByComparingTo("27.58");
	}

	@Test
	@DisplayName("Cliente : déclaration de moins de 12 mois préremplie, simulation enregistrée")
	void cliente() {
		assertThat(simulateur.hypothesesDeLaCliente(JETON).declaration()).isNull();
		when(budgets.budget(CLIENTE))
				.thenReturn(Optional.of(new BudgetCliente.Budget(d("4500"), d("800"), d("200"))));
		var declaration = simulateur.hypothesesDeLaCliente(JETON).declaration();
		assertThat(declaration.revenus()).isEqualByComparingTo("4500");
		assertThat(declaration.logement()).isEqualByComparingTo("800");
		assertThat(declaration.creditsGardes()).isEqualByComparingTo("200");

		simulateur.simulerPourLaCliente(JETON, pret("200000", "20"));
		verify(simulations).save(any(SimulationImmobiliere.class));
	}

	@Test
	@DisplayName("Hypothèses de la visiteuse : taux et frais en vigueur, mentions, jamais de déclaration")
	void hypotheses() {
		var h = simulateur.hypotheses();

		assertThat(h.taux()).extracting(SimulateurImmobilier.TauxDuree::tauxPct).containsExactly(d("3.55"), d("3.80"),
				d("3.90"));
		assertThat(h.fraisDossier()).isEqualByComparingTo("1000");
		assertThat(h.declaration()).isNull();
		assertThat(h.mentions()).containsExactly("Simulation indicative, qui ne vaut pas offre de prêt.",
				"Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.");
	}

	@Test
	@DisplayName("Interrupteur désactivé : tout est refusé ; barème périmé : aucun résultat")
	void desactiveOuPerime() {
		when(fonctionnalites.etats()).thenReturn(Map.of());
		Demande demande = pret("200000", "20");
		List<org.assertj.core.api.ThrowableAssert.ThrowingCallable> appels = List.of(simulateur::hypotheses,
				() -> simulateur.hypothesesDeLaCliente(JETON), () -> simulateur.simuler(demande),
				() -> simulateur.simulerPourLaCliente(JETON, demande));
		appels.forEach(appel -> assertThatThrownBy(appel).isInstanceOf(DemandeRefusee.class)
				.hasMessage("Le simulateur de prêt immobilier sera bientôt disponible."));

		when(fonctionnalites.etats()).thenReturn(Map.of("simulateur-credit-immo", true));
		when(baremes.exiger(PretImmobilier.TYPES)).thenThrow(new Baremes.BaremeIndisponible());
		appels.forEach(appel -> assertThatThrownBy(appel).isInstanceOf(Baremes.BaremeIndisponible.class));
		verify(simulations, never()).save(any());
	}

	@Test
	@DisplayName("Textes des durées")
	void textesDesDurees() {
		assertThat(PretImmobilier.enTexte(List.of())).isEmpty();
		assertThat(PretImmobilier.enTexte(List.of(12))).isEqualTo("12 ans");
		assertThat(PretImmobilier.enTexte(List.of(10, 12, 13, 15))).isEqualTo("10 ans, de 12 à 13 ans, ou 15 ans");
	}

}
