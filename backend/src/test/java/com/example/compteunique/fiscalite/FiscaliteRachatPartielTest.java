package com.example.compteunique.fiscalite;

import static com.example.compteunique.fiscalite.FiscaliteAssuranceVieTest.LOI_2018;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.PrelevementsRachat;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.RachatPartiel;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.Valeurs;

// AV-11 (CU-340) : fiscalité d'un rachat partiel, exemples chiffrés de la story.
class FiscaliteRachatPartielTest {

	private static final int MOINS_DE_8_ANS = 7;
	private static final int HUIT_ANS = 8;
	private static final boolean SEULE = false;
	private static final boolean COUPLE = true;
	private static final boolean PFU = false;
	private static final boolean BAREME = true;

	private static PrelevementsRachat calculer(String montant, String valeur, String primes, String primesTous,
			int anciennete, boolean couple, String dejaUtilise, boolean bareme) {
		return LOI_2018.rachatPartiel(new RachatPartiel(new BigDecimal(montant), new BigDecimal(valeur),
				new BigDecimal(primes), new BigDecimal(primesTous), anciennete, couple, new BigDecimal(dejaUtilise),
				bareme));
	}

	private static void verifier(PrelevementsRachat p, String gains, String abattement, String restant, String impot,
			String sociaux, String net) {
		assertThat(p).isEqualTo(new PrelevementsRachat(new BigDecimal(gains), new BigDecimal(abattement),
				new BigDecimal(restant), impot == null ? null : new BigDecimal(impot), new BigDecimal(sociaux),
				new BigDecimal(net)));
	}

	@Test
	@DisplayName("Critère 1 : 8 ans ou plus, 50 000 € pour 40 000 € versés, rachat de 10 000 € → gains 2 000, abattement "
			+ "restant 2 600, impôt 0, prélèvements sociaux 344, net 9 656")
	void critere1() {
		verifier(calculer("10000", "50000", "40000", "40000", HUIT_ANS, SEULE, "0", PFU), "2000.00", "2000.00",
				"2600.00", "0.00", "344.00", "9656.00");
	}

	@Test
	@DisplayName("Critère 3 : moins de 8 ans au PFU → impôt 256, prélèvements sociaux 344, net 9 400, aucun abattement")
	void critere3() {
		verifier(calculer("10000", "50000", "40000", "40000", MOINS_DE_8_ANS, SEULE, "0", PFU), "2000.00", "0.00",
				"4600.00", "256.00", "344.00", "9400.00");
	}

	@Test
	@DisplayName("Critère 4 : moins de 8 ans au barème → gain imposable 2 000, impôt non calculé, 344 prélevés")
	void critere4() {
		verifier(calculer("10000", "50000", "40000", "40000", MOINS_DE_8_ANS, SEULE, "0", BAREME), "2000.00", "0.00",
				"4600.00", null, "344.00", "9656.00");
	}

	@Test
	@DisplayName("Option barème sans effet à partir de 8 ans")
	void baremeApresHuitAns() {
		assertThat(calculer("10000", "50000", "40000", "40000", HUIT_ANS, SEULE, "0", BAREME))
				.isEqualTo(calculer("10000", "50000", "40000", "40000", HUIT_ANS, SEULE, "0", PFU));
	}

	@Test
	@DisplayName("Critère 5 : 12 000 € de gains : couple → abattement 9 200, impôt 210 ; seule → 4 600, impôt 555")
	void critere5() {
		verifier(calculer("60000", "100000", "80000", "80000", HUIT_ANS, COUPLE, "0", PFU), "12000.00", "9200.00",
				"0.00", "210.00", "2064.00", "57726.00");
		verifier(calculer("60000", "100000", "80000", "80000", HUIT_ANS, SEULE, "0", PFU), "12000.00", "4600.00",
				"0.00", "555.00", "2064.00", "57381.00");
	}

	@Test
	@DisplayName("Critère 6 : 2 000 € d'abattement déjà utilisés → le second rachat n'a que 2 600 € ; l'année suivante, "
			+ "4 600 € de nouveau ; déjà dépassé : 0, jamais négatif")
	void critere6() {
		verifier(calculer("25000", "50000", "40000", "40000", HUIT_ANS, SEULE, "2000", PFU), "5000.00", "2600.00",
				"0.00", "180.00", "860.00", "23960.00");
		verifier(calculer("25000", "50000", "40000", "40000", HUIT_ANS, SEULE, "0", PFU), "5000.00", "4600.00",
				"0.00", "30.00", "860.00", "24110.00");
		// 9 200 € utilisés mariée, puis divorcée dans l'année.
		verifier(calculer("25000", "50000", "40000", "40000", HUIT_ANS, SEULE, "9200", PFU), "5000.00", "0.00",
				"0.00", "375.00", "860.00", "23765.00");
	}

	@Test
	@DisplayName("Critère 7 : contrat sans gain (en perte, à l'équilibre, ou sans valeur) → aucun prélèvement")
	void critere7() {
		for (String valeur : List.of("38000", "40000", "0")) {
			verifier(calculer("10000", valeur, "40000", "40000", MOINS_DE_8_ANS, SEULE, "0", PFU), "0.00", "0.00",
					"4600.00", "0.00", "0.00", "10000.00");
			verifier(calculer("10000", valeur, "40000", "40000", HUIT_ANS, SEULE, "0", PFU), "0.00", "0.00", "4600.00",
					"0.00", "0.00", "10000.00");
		}
	}

	@Test
	@DisplayName("Seuil de 150 000 € tous contrats : 7,5 % jusqu'au seuil inclus, 12,8 % sur la part au-delà, abattement "
			+ "d'abord sur la part à 7,5 %")
	void seuil() {
		// 300 000 € de primes : la moitié des 100 000 € de gains à 7,5 % (moins 4 600 €), l'autre à 12,8 %.
		verifier(calculer("200000", "400000", "200000", "300000", HUIT_ANS, SEULE, "0", PFU), "100000.00", "4600.00",
				"0.00", "9805.00", "17200.00", "172995.00");
		verifier(calculer("100000", "200000", "150000", "150000", HUIT_ANS, SEULE, "0", PFU), "25000.00", "4600.00",
				"0.00", "1530.00", "4300.00", "94170.00");
	}

	@Test
	@DisplayName("Abattement plus grand que la part à 7,5 % : le reste s'impute sur la part à 12,8 %")
	void abattementSurLesDeuxParts() {
		// 5 000 € de gains, 600 000 € de primes : 1 250 € à 7,5 %, 3 750 € à 12,8 % ; il reste 400 € imposés à 12,8 %.
		verifier(calculer("10000", "20000", "10000", "600000", HUIT_ANS, SEULE, "0", PFU), "5000.00", "4600.00",
				"0.00", "51.20", "860.00", "9088.80");
	}

	@Test
	@DisplayName("Centimes : gains, impôt et prélèvements arrondis une seule fois, sur le total du virement")
	void centimes() {
		// 1 000 × (3 000 − 2 000) ÷ 3 000 = 333,33 ; 12,8 % = 42,67 ; 17,2 % = 57,33.
		verifier(calculer("1000", "3000", "2000", "2000", MOINS_DE_8_ANS, SEULE, "0", PFU), "333.33", "0.00",
				"4600.00", "42.67", "57.33", "900.00");
	}

	@Test
	@DisplayName("Même résultat que le calcul du simulateur, inchangé, quand tout le contrat est retiré")
	void commeLeSimulateur() {
		for (int anciennete : new int[] { MOINS_DE_8_ANS, HUIT_ANS }) {
			for (int primes : new int[] { 20_000, 150_000, 300_000 }) {
				double gains = primes / 2.0;
				String valeur = String.valueOf(primes + primes / 2);
				PrelevementsRachat p = calculer(valeur, valeur, String.valueOf(primes), String.valueOf(primes),
						anciennete, COUPLE, "0", PFU);
				assertThat(p.impot().doubleValue())
						.isCloseTo(LOI_2018.impot(gains, primes, anciennete, COUPLE), within(0.005));
				assertThat(p.prelevementsSociaux().doubleValue())
						.isCloseTo(LOI_2018.prelevementsSociaux(gains), within(0.005));
			}
		}
	}

	@Test
	@DisplayName("Ancienneté : 8 ans atteints le jour anniversaire de l'ouverture, pas la veille")
	void anciennete() {
		LocalDate ouverture = LocalDate.of(2018, 12, 22);
		assertThat(FiscaliteAssuranceVie.anciennete(ouverture, LocalDate.of(2026, 12, 21))).isEqualTo(7);
		assertThat(FiscaliteAssuranceVie.anciennete(ouverture, LocalDate.of(2026, 12, 22))).isEqualTo(8);
	}

	@Test
	@DisplayName("Taux lus à la date d'exécution : une version datée du 1er janvier s'applique dès ce jour")
	void versionALaDateDExecution() {
		Valeurs loi2027 = new Valeurs(LocalDate.of(2027, 1, 1), LOI_2018.tauxForfaitairePct(),
				LOI_2018.tauxReduitPct(), LOI_2018.abattementSeul(), LOI_2018.abattementCouple(),
				LOI_2018.seuilVersements(), new BigDecimal("18.60"), HUIT_ANS);
		ParametreFiscalAvRepository versions = mock(ParametreFiscalAvRepository.class);
		when(versions.findAllByOrderByDebutValiditeDesc())
				.thenReturn(List.of(new ParametreFiscalAv(loi2027, null), new ParametreFiscalAv(LOI_2018, null)));
		FiscaliteAssuranceVie fiscalite = new FiscaliteAssuranceVie(versions, null, null);

		assertThat(fiscalite.enVigueurLe(LocalDate.of(2026, 12, 31))).isEqualTo(LOI_2018);
		assertThat(fiscalite.enVigueurLe(LocalDate.of(2027, 1, 1))).isEqualTo(loi2027);
	}

}
