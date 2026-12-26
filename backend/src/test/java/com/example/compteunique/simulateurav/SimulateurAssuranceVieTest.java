package com.example.compteunique.simulateurav;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.ParametresPublics;
import com.example.compteunique.catalogue.ParametresPublics.FondsEuros;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ParametresGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.QuotaNonCoteAv;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Frequence;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Projection;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.Demande;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.SimulationRefusee;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TypeFrais;

// CU-548 (AV-18) et CU-549 (AV-19) : critères d'acceptation du simulateur, valeurs lues dans les paramètres.
class SimulateurAssuranceVieTest {

	static final FiscaliteAssuranceVie.Valeurs FISCALITE = new FiscaliteAssuranceVie.Valeurs(LocalDate.of(2018, 1, 1),
			new BigDecimal("12.80"), new BigDecimal("7.50"), new BigDecimal("4600"), new BigDecimal("9200"),
			new BigDecimal("150000"), new BigDecimal("17.20"), 8);

	static final ParametresSimulateurAv.Valeurs HYPOTHESES = new ParametresSimulateurAv.Valeurs(
			LocalDate.of(2026, 1, 1), new BigDecimal("3.00"), new BigDecimal("4.00"), new BigDecimal("5.00"),
			new BigDecimal("4.00"), new BigDecimal("0.65"), new BigDecimal("100"), new BigDecimal("10000000"), 1, 30,
			new BigDecimal("8.00"), new BigDecimal("5.00"), new BigDecimal("5.00"), false);

	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final ParametresSimulateurAv parametres = mock(ParametresSimulateurAv.class);
	private final FiscaliteAssuranceVie fiscalite = mock(FiscaliteAssuranceVie.class);
	private final ParametresTarifaires tarifs = mock(ParametresTarifaires.class);
	private final ParametresGestion gestion = mock(ParametresGestion.class);
	private final ParametresPublics publics = mock(ParametresPublics.class);
	private final SimulateurAssuranceVie simulateur = new SimulateurAssuranceVie(fonctionnalites, parametres,
			fiscalite, tarifs, gestion, publics);

	@BeforeEach
	void contexte() {
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurAssuranceVie.INTERRUPTEUR, true));
		when(parametres.enVigueur()).thenReturn(HYPOTHESES);
		when(fiscalite.enVigueur()).thenReturn(FISCALITE);
		when(tarifs.taux(Produit.AV, TypeFrais.UNITES_DE_COMPTE)).thenReturn(new BigDecimal("0.65"));
		when(tarifs.taux(Produit.AV, TypeFrais.GESTION_PILOTEE)).thenReturn(new BigDecimal("0.20"));
		List<QuotaNonCoteAv> quotas = List.of(quota(ProfilGestion.PRUDENT, "75"), quota(ProfilGestion.EQUILIBRE, "50"),
				quota(ProfilGestion.DYNAMIQUE, "25"));
		when(gestion.quotas()).thenReturn(quotas);
		Map<String, String> mentions = Map.of("taux-non-garanti", "Taux non garanti.", "perte-capital-uc",
				"Risque de perte en capital.", "estimation-non-contractuelle", "Estimation non contractuelle.",
				"gains-per", "hors sujet");
		Map<Produit, BigDecimal> fraisEntree = new HashMap<>();
		fraisEntree.put(Produit.AV, BigDecimal.ZERO);
		when(publics.lire()).thenReturn(new ParametresPublics.Vue(Map.of(),
				new FondsEuros(new BigDecimal("2.90"), LocalDate.of(2026, 1, 1), null, null), null, Map.of(),
				fraisEntree, mentions, Map.of()));
	}

	private static QuotaNonCoteAv quota(ProfilGestion profil, String fonds) {
		QuotaNonCoteAv q = mock(QuotaNonCoteAv.class);
		when(q.getProfil()).thenReturn(profil);
		when(q.getPartFondsEurosPct()).thenReturn(new BigDecimal(fonds));
		return q;
	}

	private static Demande demande(String initial, String programme, Frequence frequence, int duree,
			ProfilGestion profil, String part, String rendementUc, String fraisUc, boolean couple) {
		return new Demande(new BigDecimal(initial), programme == null ? null : new BigDecimal(programme), frequence,
				duree, profil, part == null ? null : new BigDecimal(part), new BigDecimal("2.90"),
				new BigDecimal(rendementUc), new BigDecimal("0.65"), new BigDecimal(fraisUc), BigDecimal.ZERO, couple);
	}

	private SimulateurAssuranceVie.Resultat simuler(Demande d) {
		return simulateur.simuler(d).avecVosValeurs();
	}

	/** 10 000 €, équilibré, 8 ans, avec les frais saisis (gestion partout, versement). */
	private static Demande avecFrais(String programme, String gestion, String gestionUc, String versement) {
		return new Demande(new BigDecimal("10000"), new BigDecimal(programme),
				"0".equals(programme) ? Frequence.AUCUNE : Frequence.MENSUELLE, 8, ProfilGestion.EQUILIBRE, null,
				new BigDecimal("2.90"), new BigDecimal("4"), new BigDecimal(gestion), new BigDecimal(gestionUc),
				new BigDecimal(versement), false);
	}

	@Test
	@DisplayName("Hypothèses : valeurs en vigueur ; frais du fonds en euros vides dans les tarifs → 0,65 % provisoire")
	void hypotheses() {
		var h = simulateur.hypotheses();

		assertThat(h.rendementFondsEurosPct()).isEqualByComparingTo("2.90");
		assertThat(h.dateTauxFondsEuros()).isEqualTo(LocalDate.of(2026, 1, 1));
		assertThat(h.fraisFondsEurosPct()).isEqualByComparingTo("0.65");
		assertThat(h.fraisFondsEurosProvisoires()).isTrue();
		assertThat(h.rendementsUcProvisoires()).isTrue();
		assertThat(h.fraisVersementPct()).isEqualByComparingTo("0");
		assertThat(h.profils()).extracting(SimulateurAssuranceVie.Gestion::profil).containsExactly(
				ProfilGestion.PRUDENT, ProfilGestion.EQUILIBRE, ProfilGestion.DYNAMIQUE);
		var dynamique = h.profils().get(2);
		assertThat(dynamique.partFondsEurosPct()).isEqualByComparingTo("25");
		assertThat(dynamique.rendementUcPct()).isEqualByComparingTo("5.00");
		assertThat(dynamique.fraisUcPct()).as("gestion pilotée : 0,65 + 0,20").isEqualByComparingTo("0.85");
		assertThat(h.gestionLibre().rendementUcPct()).isEqualByComparingTo("4.00");
		assertThat(h.gestionLibre().fraisUcPct()).as("gestion libre").isEqualByComparingTo("0.65");
		assertThat(h.limites().versementInitialMin()).isEqualByComparingTo("100");
		assertThat(h.limites().dureeMaxAns()).isEqualTo(30);
		assertThat(h.fiscalite()).isEqualTo(FISCALITE);
		assertThat(h.mentions()).containsExactly("Estimation non contractuelle.", "Taux non garanti.",
				"Risque de perte en capital.");
	}

	@Test
	@DisplayName("Hypothèses : frais du fonds en euros renseignés dans les tarifs → priorité au tarif, pas provisoire")
	void fraisFondsEurosDuTarif() {
		when(tarifs.taux(Produit.AV, TypeFrais.FONDS_EUROS)).thenReturn(new BigDecimal("0.70"));

		var h = simulateur.hypotheses();

		assertThat(h.fraisFondsEurosPct()).isEqualByComparingTo("0.70");
		assertThat(h.fraisFondsEurosProvisoires()).isFalse();
	}

	@Test
	@DisplayName("Interrupteur désactivé : 409 « bientôt disponible »")
	void interrupteurDesactive() {
		when(fonctionnalites.etats()).thenReturn(Map.of());

		assertThatThrownBy(simulateur::hypotheses).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.CONFLICT));
		assertThatThrownBy(() -> simulateur.simuler(null)).isInstanceOf(DemandeRefusee.class);
	}

	@Test
	@DisplayName("AV-18 scénario 1 : 10 000 € + 100 €/mois, 8 ans, équilibré → 19 600 € versés, capital, gains, frais")
	void scenario1() {
		var r = simuler(demande("10000", "100", Frequence.MENSUELLE, 8, ProfilGestion.EQUILIBRE, null, "4.00",
				"0.85", false));

		assertThat(r.versementsCumules()).isEqualByComparingTo("19600");
		assertThat(r.partFondsEurosPct()).isEqualByComparingTo("50");
		assertThat(r.capital()).isGreaterThan(r.versementsCumules());
		assertThat(r.gains()).isEqualByComparingTo(r.capital().subtract(r.versementsCumules()));
		assertThat(r.fraisEstimes()).isPositive();
		assertThat(r.annees()).hasSize(8);
		assertThat(r.annees().getLast().capital()).isEqualByComparingTo(r.capital());
		assertThat(r.sortie().abattement()).as("8 ans : abattement").isEqualByComparingTo("4600");
		assertThat(r.sortie().economieImpot()).isNull();
		assertThat(r.sortie().anneesRestantes()).isNull();
	}

	@Test
	@DisplayName("AV-18 scénario 2 : 10 000 € en unités de compte seules, 4 %, frais 0,65 %, 10 ans → 13 868 €, frais 934 €")
	void scenario2() {
		var r = simuler(demande("10000", null, Frequence.AUCUNE, 10, null, "0", "4", "0.65", false));

		assertThat(r.capital()).isEqualByComparingTo("13868");
		assertThat(r.fraisEstimes()).isEqualByComparingTo("934");
		assertThat(r.partFondsEurosPct()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("AV-18 scénario 3 : profil dynamique → 25 % en fonds en euros (paramètre de la gestion pilotée)")
	void scenario3() {
		var equilibre = simuler(demande("10000", null, Frequence.AUCUNE, 10, ProfilGestion.EQUILIBRE, "90",
				"4", "0.85", false));
		var dynamique = simuler(demande("10000", null, Frequence.AUCUNE, 10, ProfilGestion.DYNAMIQUE, "90",
				"4", "0.85", false));

		assertThat(dynamique.partFondsEurosPct()).as("la part saisie est ignorée avec un profil").isEqualByComparingTo("25");
		assertThat(dynamique.capital()).isNotEqualByComparingTo(equilibre.capital());
	}

	@Test
	@DisplayName("AV-18 scénarios 4 et 5 : saisie hors limites → un message par champ, aucun résultat")
	void horsLimites() {
		assertThatThrownBy(() -> simulateur.simuler(demande("50", null, Frequence.AUCUNE, 35, null, "120", "10", "5.01",
				false))).isInstanceOfSatisfying(SimulationRefusee.class, r -> assertThat(r.getChamps())
						.containsEntry("versementInitial", "Le versement initial doit être d'au moins 100 €.")
						.containsEntry("dureeAns", "La durée doit être comprise entre 1 et 30 ans.")
						.containsEntry("partFondsEurosPct", "La part en fonds en euros doit être comprise entre 0 et 100 %.")
						.containsEntry("rendementUcPct", "Le rendement doit être compris entre 0 et 8 %.")
						.containsEntry("fraisUcPct", "Les frais doivent être compris entre 0 et 5 %.")
						.doesNotContainKey("rendementFondsEurosPct"));
		assertThatThrownBy(() -> simulateur.simuler(demande("20000000", "0", Frequence.MENSUELLE, 0, null, "50", "-1",
				"0.655", false))).isInstanceOfSatisfying(SimulationRefusee.class, r -> assertThat(r.getChamps())
						.containsEntry("versementInitial", "Le versement initial ne doit pas dépasser 10 000 000 €.")
						.containsEntry("versementProgramme",
								"Saisissez un versement programmé supérieur à 0 €, ou choisissez « Aucune ».")
						.containsEntry("dureeAns", "La durée doit être comprise entre 1 et 30 ans.")
						.containsEntry("rendementUcPct", "Le rendement doit être compris entre 0 et 8 %.")
						.containsEntry("fraisUcPct", "Les frais doivent être compris entre 0 et 5 %.")
						.hasSize(5));
		assertThatThrownBy(() -> simulateur.simuler(demande("1000", "20000000", Frequence.TRIMESTRIELLE, 5, null, "50",
				"4", "0.65", false))).isInstanceOfSatisfying(SimulationRefusee.class, r -> assertThat(r.getChamps())
						.containsOnlyKeys("versementProgramme"));
		assertThatThrownBy(() -> simulateur.simuler(null)).isInstanceOf(SimulationRefusee.class);
	}

	@Test
	@DisplayName("Limites exactes acceptées : 100 €, 1 et 30 ans, rendement 8 %, frais 5 %, 0 et 100 % en fonds en euros")
	void limitesExactes() {
		assertThat(simuler(demande("100", null, Frequence.AUCUNE, 1, null, "0", "8", "5", false)).capital())
				.isPositive();
		assertThat(simuler(demande("100", null, Frequence.AUCUNE, 30, null, "100", "0", "0", false))
				.annees()).hasSize(30);
	}

	@Test
	@DisplayName("AV-19 scénario 1 : seule, 10 000 € de gains en unités de compte après 8 ans → 405 € et 1 720 €")
	void sortieApresHuitAns() {
		var s = SimulateurAssuranceVie.sortie(new Projection(50_000, 0, 50_000, 0, 60_000, List.of()), 8, false, FISCALITE);

		assertThat(s.impot()).isEqualByComparingTo("405");
		assertThat(s.prelevementsSociaux()).isEqualByComparingTo("1720");
		assertThat(s.capitalNet()).isEqualByComparingTo("57875");
		assertThat(s.abattement()).isEqualByComparingTo("4600");
	}

	@Test
	@DisplayName("AV-19 scénario 2 : 6 ans, 2 000 € de gains en unités de compte → 256 € et 344 €, économie à 8 ans")
	void sortieAvantHuitAns() {
		var s = SimulateurAssuranceVie.sortie(new Projection(20_000, 0, 20_000, 0, 22_000, List.of()), 6, false, FISCALITE);

		assertThat(s.impot()).isEqualByComparingTo("256");
		assertThat(s.prelevementsSociaux()).isEqualByComparingTo("344");
		assertThat(s.abattement()).isNull();
		assertThat(s.anneesRestantes()).isEqualTo(2);
		assertThat(s.economieImpot()).as("mêmes gains, couverts par l'abattement à 8 ans").isEqualByComparingTo("256");
	}

	@Test
	@DisplayName("AV-19 scénario 3 : couple, 10 000 € de gains en unités de compte après 8 ans → 60 € et 1 720 €")
	void sortieCouple() {
		var s = SimulateurAssuranceVie.sortie(new Projection(50_000, 0, 50_000, 0, 60_000, List.of()), 8, true, FISCALITE);

		assertThat(s.impot()).isEqualByComparingTo("60");
		assertThat(s.prelevementsSociaux()).isEqualByComparingTo("1720");
		assertThat(s.abattement()).isEqualByComparingTo("9200");
	}

	@Test
	@DisplayName("AV-19 scénario 4 : 100 % fonds en euros → aucun prélèvement social à la sortie")
	void sortieFondsEuros() {
		var r = simuler(demande("100000", "100", Frequence.MENSUELLE, 12, null, "100", "4", "0.65", false));

		assertThat(r.sortie().gainsUc()).isEqualByComparingTo("0");
		assertThat(r.sortie().gainsFondsEuros()).isPositive();
		assertThat(r.sortie().prelevementsSociaux()).isEqualByComparingTo("0");
		assertThat(r.sortie().impot()).isPositive();
	}

	@Test
	@DisplayName("Prélèvements sociaux jamais supérieurs à ceux des gains du contrat (fonds en euros en perte)")
	void prelevementsBornesParLesGains() {
		var s = SimulateurAssuranceVie.sortie(new Projection(20_000, 10_000, 10_000, 9_000, 10_500, List.of()), 9, false,
				FISCALITE);

		assertThat(s.impot()).isEqualByComparingTo("0");
		assertThat(s.prelevementsSociaux()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("CU-708 : valeurs par défaut → 22 800 €, deux résultats identiques et 0 € d'écart ; base 2 039 € → 351 €")
	void memesFrais() {
		var c = simulateur.simuler(avecFrais("100", "0.65", "0.85", "0"));

		assertThat(c.avecVosValeurs()).usingRecursiveComparison().withComparatorForType(BigDecimal::compareTo,
				BigDecimal.class).isEqualTo(c.avecNosFrais());
		assertThat(c.ecart()).isEqualByComparingTo("0");
		assertThat(c.avecNosFrais().capital()).isEqualByComparingTo("22800");
		assertThat(c.avecNosFrais().fraisEstimes()).isEqualByComparingTo("1026");
		assertThat(c.avecNosFrais().sortie().gainsUc()).isEqualByComparingTo("2039");
		assertThat(c.avecNosFrais().sortie().gainsSoumis()).isEqualByComparingTo("2039");
		assertThat(c.avecNosFrais().sortie().fraisVersement()).isEqualByComparingTo("0");
		assertThat(c.avecNosFrais().sortie().prelevementsSociaux()).isEqualByComparingTo("351");
	}

	@Test
	@DisplayName("CU-708 : 2 % de frais de gestion et 3 % sur versement → 20 596 €, 2 204 € d'écart ; base 586 € → 101 €")
	void fraisDUneAutreBanque() {
		var c = simulateur.simuler(avecFrais("100", "2", "2", "3"));
		var r = c.avecVosValeurs();

		assertThat(r.capital()).isEqualByComparingTo("20596");
		assertThat(c.avecNosFrais().capital()).isEqualByComparingTo("22800");
		assertThat(c.ecart()).isEqualByComparingTo("2204");
		assertThat(r.versementsCumules()).as("frais compris").isEqualByComparingTo("19600");
		assertThat(r.montantInvesti()).isEqualByComparingTo("19012");
		assertThat(r.gains()).isEqualByComparingTo("996");
		assertThat(r.fraisEstimes()).as("gestion et versement").isEqualByComparingTo("3230");
		assertThat(r.sortie().fraisVersement()).as("déduits des gains").isEqualByComparingTo("588");
		assertThat(r.sortie().gainsSoumis()).isEqualByComparingTo("586");
		assertThat(r.sortie().prelevementsSociaux()).isEqualByComparingTo("101");
	}

	@Test
	@DisplayName("CU-708 : 10 000 € seuls, 2 % et 3 % → 10 774 € contre 12 180 €")
	void versementSeul() {
		var c = simulateur.simuler(avecFrais("0", "2", "2", "3"));

		assertThat(c.avecVosValeurs().capital()).isEqualByComparingTo("10774");
		assertThat(c.avecNosFrais().capital()).isEqualByComparingTo("12180");
	}

	@Test
	@DisplayName("CU-708 : frais sur versement de 5 % acceptés ; 5,01 % ou absents refusés")
	void limiteFraisSurVersement() {
		assertThat(simuler(avecFrais("0", "5", "5", "5")).capital()).isPositive();
		var trop = avecFrais("0", "2", "2", "5.01");
		assertThatThrownBy(() -> simulateur.simuler(trop)).isInstanceOfSatisfying(SimulationRefusee.class,
				e -> assertThat(e.getChamps()).containsOnly(
						Map.entry("fraisVersementPct", "Les frais doivent être compris entre 0 et 5 %.")));
	}

	@Test
	@DisplayName("CU-708 : estimation de la souscription = nos frais et nos hypothèses ; paramètre des frais vide → 0 %")
	void estimation() {
		assertThat(simulateur.estimer(new BigDecimal("10000"), new BigDecimal("100"), Frequence.MENSUELLE, 8,
				ProfilGestion.EQUILIBRE)).isEqualByComparingTo("22800");

		ParametresPublics.Vue vue = publics.lire();
		when(publics.lire()).thenReturn(new ParametresPublics.Vue(Map.of(), vue.fondsEurosAv(), null, Map.of(), Map.of(),
				vue.mentions(), Map.of()));
		assertThat(simulateur.hypotheses().fraisVersementPct()).isEqualByComparingTo("0");
	}

}
