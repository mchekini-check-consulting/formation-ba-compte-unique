package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// CU-355 : calculs du simulateur (taux provisoires 5,50 % et assurance 0,30 %).
class CalculCreditTest {

	private static final BigDecimal NOMINAL = new BigDecimal("5.50");
	private static final BigDecimal ASSURANCE = new BigDecimal("0.30");

	@Test
	@DisplayName("10 000 € sur 60 mois : mensualité 193,51 € dont 2,50 € d'assurance, TAEG 6,21 %, coût total 1 610,60 €")
	void exempleDeLaStory() {
		var r = CalculCredit.calculer(new BigDecimal("10000"), 60, NOMINAL, ASSURANCE);

		assertThat(r.mensualiteHorsAssurance()).isEqualByComparingTo("191.01");
		assertThat(r.assuranceMensuelle()).isEqualByComparingTo("2.50");
		assertThat(r.mensualite()).isEqualByComparingTo("193.51");
		assertThat(r.taegPct()).isEqualByComparingTo("6.21");
		assertThat(r.montantTotalDu()).isEqualByComparingTo("11610.60");
		assertThat(r.coutTotal()).isEqualByComparingTo("1610.60");
	}

	@Test
	@DisplayName("Le TAEG est supérieur au taux nominal (assurance comprise) et le coût total est la somme due moins "
			+ "le montant emprunté")
	void bornes() {
		var petit = CalculCredit.calculer(new BigDecimal("200"), 4, NOMINAL, ASSURANCE);
		var grand = CalculCredit.calculer(new BigDecimal("75000"), 84, NOMINAL, ASSURANCE);

		assertThat(petit.mensualite()).isEqualByComparingTo("50.62");
		assertThat(grand.mensualite()).isEqualByComparingTo("1096.50");
		assertThat(grand.taegPct()).isGreaterThan(NOMINAL);
		assertThat(grand.coutTotal()).isEqualByComparingTo(grand.montantTotalDu().subtract(new BigDecimal("75000")));
	}

	@Test
	@DisplayName("Crédit à 0 % sans assurance : mensualité = montant / durée, TAEG et coût nuls")
	void creditGratuit() {
		var r = CalculCredit.calculer(new BigDecimal("1200"), 12, BigDecimal.ZERO, BigDecimal.ZERO);

		assertThat(r.mensualite()).isEqualByComparingTo("100.00");
		assertThat(r.taegPct()).isEqualByComparingTo("0");
		assertThat(r.coutTotal()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("Taux d'endettement (CU-367) : (loyer + crédits en cours + nouvelle mensualité) / revenus nets")
	void tauxEndettement() {
		assertThat(CalculCredit.tauxEndettement(new BigDecimal("2500"), new BigDecimal("700"), new BigDecimal("193.51")))
				.isEqualByComparingTo("35.74");
		assertThat(CalculCredit.tauxEndettement(BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.ONE)).isNull();
		assertThat(CalculCredit.tauxEndettement(null, BigDecimal.TEN, BigDecimal.ONE)).isNull();
	}

}
