package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

// CU-589 : l'ajout des frais au TAEG ne change aucun résultat du crédit à la consommation. Valeurs produites par le code
// d'avant CU-584 (main 233c757), taux de 5,50 % et assurance de 0,30 %.
class CalculCreditConsoInchangeTest {

	@ParameterizedTest
	@CsvSource(textBlock = """
			200, 4, 50.62, 6.10, 2.48, 202.48
			200, 12, 17.22, 6.24, 6.64, 206.64
			200, 60, 3.87, 6.21, 32.20, 232.20
			200, 84, 2.92, 6.15, 45.28, 245.28
			3000, 4, 759.36, 6.14, 37.44, 3037.44
			3000, 12, 258.26, 6.21, 99.12, 3099.12
			3000, 60, 58.05, 6.21, 483.00, 3483.00
			3000, 84, 43.86, 6.19, 684.24, 3684.24
			3000.01, 4, 759.37, 6.15, 37.47, 3037.48
			3000.01, 12, 258.26, 6.21, 99.11, 3099.12
			3000.01, 60, 58.05, 6.21, 482.99, 3483.00
			3000.01, 84, 43.86, 6.19, 684.23, 3684.24
			6000, 4, 1518.73, 6.15, 74.92, 6074.92
			6000, 12, 516.52, 6.21, 198.24, 6198.24
			6000, 60, 116.11, 6.21, 966.60, 6966.60
			6000, 84, 87.72, 6.19, 1368.48, 7368.48
			15000, 4, 3796.82, 6.14, 187.28, 15187.28
			15000, 12, 1291.30, 6.21, 495.60, 15495.60
			15000, 60, 290.27, 6.21, 2416.20, 17416.20
			15000, 84, 219.30, 6.19, 3421.20, 18421.20
			42000.50, 4, 10631.21, 6.14, 524.34, 42524.84
			42000.50, 12, 3615.69, 6.21, 1387.78, 43388.28
			42000.50, 60, 812.76, 6.21, 6765.10, 48765.60
			42000.50, 84, 614.05, 6.19, 9579.70, 51580.20
			75000, 4, 18984.08, 6.14, 936.32, 75936.32
			75000, 12, 6456.51, 6.21, 2478.12, 77478.12
			75000, 60, 1451.34, 6.21, 12080.40, 87080.40
			75000, 84, 1096.50, 6.19, 17106.00, 92106.00
			""")
	@DisplayName("Mensualité, TAEG, coût total et montant dû identiques à ceux d'avant")
	void inchange(BigDecimal montant, int mois, BigDecimal mensualite, BigDecimal taeg, BigDecimal cout, BigDecimal du) {
		var r = CalculCredit.calculer(montant, mois, new BigDecimal("5.50"), new BigDecimal("0.30"));

		assertThat(r.mensualite()).isEqualTo(mensualite);
		assertThat(r.taegPct()).isEqualTo(taeg);
		assertThat(r.coutTotal()).isEqualTo(cout);
		assertThat(r.montantTotalDu()).isEqualTo(du);
	}

}
