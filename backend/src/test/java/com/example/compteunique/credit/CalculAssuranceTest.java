package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.example.compteunique.credit.CalculAssurance.Cout;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;

// CU-606 : coûts et conditions, avec les exemples du ticket (200 000 €, frais de 1 000 € et 2 660 €).
class CalculAssuranceTest {

	private static final BigDecimal MONTANT = d("200000");

	private static BigDecimal d(String valeur) {
		return new BigDecimal(valeur);
	}

	@ParameterizedTest
	@CsvSource({ "240, 0.30, 50, 4800, 12000", "264, 0.30, 50, 4800, 13200", "240, 0.45, 75, 7200, 18000" })
	@DisplayName("Assurance de la banque : par mois, sur 8 ans et au total, décalage compris")
	void coutBanque(int mois, String tarif, String mensuel, String huitAns, String total) {
		Cout c = CalculAssurance.banque(MONTANT, mois, d(tarif));
		assertThat(c.mensuel()).isEqualByComparingTo(mensuel);
		assertThat(c.huitAns()).isEqualByComparingTo(huitAns);
		assertThat(c.total()).isEqualByComparingTo(total);
	}

	@Test
	@DisplayName("Autre assureur : coût total ÷ nombre de mois, arrondi au centime ; les coûts saisis ne changent pas")
	void coutAutre() {
		assertThat(CalculAssurance.autre(d("7200"), d("2880"), 240).mensuel()).isEqualByComparingTo("30");
		Cout c = CalculAssurance.autre(d("7201"), d("2880.5"), 264);
		assertThat(c.mensuel()).isEqualByComparingTo("27.28");
		assertThat(c.total()).isEqualByComparingTo("7201");
		assertThat(c.huitAns()).isEqualByComparingTo("2880.50");
	}

	@ParameterizedTest
	@CsvSource({ "0, 3.80, 50, 0.50", "0, 3.80, 30, 0.30", "0, 3.80, 75, 0.74", "24, 3.90, 50, 0.46" })
	@DisplayName("Taux annuel de l'assurance : TAEG avec moins TAEG sans, arrondi à la fin (0,50 % et non 0,49 %)")
	void tauxAnnuel(int decalage, String taux, String mensuel, String attendu) {
		assertThat(CalculCredit.tauxAnnuelAssurance(MONTANT, decalage, 240, d(taux), d(mensuel), d("3660")))
				.isEqualByComparingTo(attendu);
	}

	@ParameterizedTest
	@CsvSource({ "30, 1220.99, 4.39", "50, 1240.99, 4.58", "75, 1265.99, 4.83" })
	@DisplayName("Mensualité et TAEG du prêt selon l'assurance")
	void pretAvecAssurance(String mensuel, String mensualite, String taeg) {
		var r = CalculCredit.decaler(MONTANT, 0, 240, d("3.80"), d(mensuel), d("3660")).apres();
		assertThat(r.mensualite()).isEqualByComparingTo(mensualite);
		assertThat(r.taegPct()).isEqualByComparingTo(taeg);
	}

	@ParameterizedTest
	@CsvSource({ "200000, 0, 0, true", "200001, 0, 0, false", "200000.01, 0, 0, false", "150000, 80000, 50, true",
			"150000, 80000, 100, false", "150000, 100000, 50, true", "150000, 100001, 50, false", "200000, 80000, 0, true" })
	@DisplayName("Part assurée : 200 000 € compris, prêts en cours comptés à la part indiquée")
	void montant(String montant, String capital, int part, boolean sansQuestion) {
		assertThat(CalculAssurance.montantSansQuestion(d(montant), List.of(CalculAssurance.assure(d(capital), part))))
				.isEqualTo(sansQuestion);
	}

	@ParameterizedTest
	@CsvSource({ "2047-03-31, 1987-04-01, true", "2047-03-31, 1987-03-31, false", "2048-02-28, 1988-02-29, true",
			"2048-02-29, 1988-02-29, false", "2047-03-31, , false" })
	@DisplayName("Fin du prêt strictement avant le jour des 60 ans, né un 29 février compris ; naissance inconnue : non")
	void age(LocalDate fin, LocalDate naissance, boolean avant) {
		assertThat(CalculAssurance.avantSoixanteAns(fin, naissance)).isEqualTo(avant);
	}

	@ParameterizedTest
	@CsvSource({ "2027-03-31, 240, 2047-03-31", "2027-08-31, 246, 2048-02-29", "2027-08-31, 258, 2049-02-28",
			"2028-02-29, 240, 2048-02-29", "2028-02-29, 252, 2049-02-28", "2027-08-31, 252, 2048-08-31", ", 240, 2047-02-28" })
	@DisplayName("Fin du prêt : date limite, ou aujourd'hui + 3 mois ; fins de mois et 29 février")
	void fin(LocalDate limite, int mois, LocalDate attendue) {
		assertThat(CalculAssurance.finDuPret(limite, LocalDate.of(2026, 11, 30), mois)).isEqualTo(attendue);
	}

	@Test
	@DisplayName("Garanties exigées : 4 pour y habiter, décès et perte totale d'autonomie pour louer")
	void garanties() {
		assertThat(CalculAssurance.exigees(UsageBien.RESIDENCE_PRINCIPALE)).containsExactly(GarantieAssurance.values());
		assertThat(CalculAssurance.exigees(UsageBien.RESIDENCE_SECONDAIRE)).hasSize(4);
		assertThat(CalculAssurance.exigees(UsageBien.LOCATION)).containsExactly(GarantieAssurance.DECES,
				GarantieAssurance.PERTE_AUTONOMIE);
	}

}
