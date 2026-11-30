package com.example.compteunique.arrondi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Décisions PO du 29/11/2026 : arrondi unique et décimales des parts.
class ArrondiTest {

	@Test
	@DisplayName("Arrondi au plus proche, la moitié vers le haut : 25,625 → 25,63 (et 25,635 → 25,64)")
	void moitieVersLeHaut() {
		assertThat(Arrondi.euros(new BigDecimal("25.625"))).isEqualTo(new BigDecimal("25.63"));
		assertThat(Arrondi.euros(new BigDecimal("25.635"))).isEqualTo(new BigDecimal("25.64"));
		assertThat(Arrondi.euros(new BigDecimal("25.6249"))).isEqualTo(new BigDecimal("25.62"));
		assertThat(Arrondi.euros(new BigDecimal("4100"), new BigDecimal("160"))).isEqualTo(new BigDecimal("25.63"));
	}

	@Test
	@DisplayName("D3 : 6 décimales des parts (paramètre) : 3 000 € à 9 082,68 € se relisent 3 000,00 €")
	void sixDecimales() {
		BigDecimal vl = new BigDecimal("9082.68");
		BigDecimal parts = new DecimalesParts(6).parts(new BigDecimal("3000"), vl);
		assertThat(parts).isEqualTo(new BigDecimal("0.330299"));
		assertThat(Arrondi.euros(parts.multiply(vl))).isEqualTo(new BigDecimal("3000.00"));
		assertThat(new DecimalesParts(4).parts(new BigDecimal("3000"), vl)).isEqualTo(new BigDecimal("0.3303"));
		assertThatThrownBy(() -> new DecimalesParts(7)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new DecimalesParts(-1)).isInstanceOf(IllegalArgumentException.class);
	}

}
