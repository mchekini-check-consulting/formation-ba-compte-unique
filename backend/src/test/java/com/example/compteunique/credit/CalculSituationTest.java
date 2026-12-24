package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.example.compteunique.credit.CalculSituation.Calcul;
import com.example.compteunique.credit.CalculSituation.Entree;

// CU-602 : exemples de la story, prêt de 200 000 € sur 20 ans (1 240,99 € par mois) et salaire de 4 500 €.
class CalculSituationTest {

	private static List<BigDecimal> liste(String montants) {
		return montants == null ? List.of() : Stream.of(montants.split(" ")).map(BigDecimal::new).toList();
	}

	private static BigDecimal d(String montant) {
		return montant == null ? null : new BigDecimal(montant);
	}

	private static Calcul calculer(String loyersRecus, String part, String credits, String loyer, String pension) {
		return CalculSituation.calculer(new Entree(liste("4500"), List.of(), List.of(), null, d(loyersRecus), d(part),
				d(pension), liste(credits), d(loyer), d("1240.99")));
	}

	@ParameterizedTest(name = "loyers reçus {0}, crédits {1}, loyer compté {2}, pension versée {3} : {4} %")
	@CsvSource({ ", 200, , , 32.02", "600, 200, , , 29.29", ", 200, 900, , 52.02", ", 200, , 300, 34.31", ", , , , 27.58" })
	void tauxEffort(String loyersRecus, String credits, String loyer, String pension, String attendu) {
		assertThat(calculer(loyersRecus, "70", credits, loyer, pension).tauxEffortPct()).isEqualByComparingTo(attendu);
	}

	@Test
	@DisplayName("Loyers reçus de 600 € : 420 € comptés ; sans barème, le taux est à calculer, sauf sans loyer")
	void loyersRecus() {
		assertThat(calculer("600", "70", "200", null, null).loyersComptes()).isEqualByComparingTo("420");
		Calcul sansBareme = calculer("600", null, "200", null, null);
		assertThat(sansBareme.revenus()).isNull();
		assertThat(sansBareme.tauxEffortPct()).isNull();
		assertThat(calculer(null, null, "200", null, null).tauxEffortPct()).isEqualByComparingTo("32.02");
	}

	@ParameterizedTest
	@CsvSource({ "3000 1800, 200, false", "3000, 250, true", "0 1800, 75, false", ", 0, false" })
	@DisplayName("Primes : moyenne mensuelle des années saisies, « À étudier » s'il en manque une")
	void primes(String annees, String moyenne, boolean aEtudier) {
		Calcul c = CalculSituation.calculer(new Entree(List.of(), liste(annees), List.of(), null, null, null, null, List.of(), null, null));
		assertThat(c.primes()).isEqualByComparingTo(moyenne);
		assertThat(c.revenus()).isEqualByComparingTo(moyenne);
		assertThat(c.primesAEtudier()).isEqualTo(aEtudier);
	}

	@ParameterizedTest
	@CsvSource({ "30000 36000 42000, 3000, false", "30000 36000, 2750, true" })
	@DisplayName("Activité indépendante : moyenne mensuelle sur 3 ans, « À étudier » avec moins d'années")
	void independant(String annees, String moyenne, boolean aEtudier) {
		Calcul c = CalculSituation.calculer(new Entree(List.of(), List.of(), liste(annees), null, null, null, null, List.of(), null, null));
		assertThat(c.independant()).isEqualByComparingTo(moyenne);
		assertThat(c.independantAEtudier()).isEqualTo(aEtudier);
	}

	@ParameterizedTest
	@CsvSource({ "4500", "5000" })
	@DisplayName("Pension versée égale ou supérieure aux revenus, ou prêt non calculé : taux à calculer")
	void aCalculer(String pension) {
		assertThat(calculer(null, null, "200", null, pension).tauxEffortPct()).isNull();
		assertThat(CalculSituation.calculer(new Entree(liste("4500"), List.of(), List.of(), null, null, null, null, List.of(), null, null))
				.tauxEffortPct()).isNull();
	}

}
