package com.example.compteunique.simulateurav;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// CU-548 : limite de débit du simulateur public, par adresse IP et par minute.
class LimiteDeDebitTest {

	private static final long MINUTE = 60_000;

	@Test
	@DisplayName("60 simulations par minute et par adresse ; la 61e est refusée ; la minute suivante repart de zéro")
	void parAdresseEtParMinute() {
		LimiteDeDebit limite = new LimiteDeDebit(60);
		long t = 100 * MINUTE;

		for (int i = 0; i < 60; i++) {
			assertThat(limite.autoriser("203.0.113.7", t + i)).isTrue();
		}
		assertThat(limite.autoriser("203.0.113.7", t + 59_999)).isFalse();
		assertThat(limite.autoriser("198.51.100.1", t + 1)).as("autre adresse").isTrue();
		assertThat(limite.autoriser("203.0.113.7", t + MINUTE)).as("minute suivante").isTrue();
		assertThat(limite.autoriser(null, t)).as("adresse inconnue : comptée à part").isTrue();
	}

	@Test
	@DisplayName("Mémoire bornée : au-delà de 10 000 adresses, celles d'une minute passée sont oubliées")
	void memoireBornee() {
		LimiteDeDebit limite = new LimiteDeDebit(60);
		for (int i = 0; i <= LimiteDeDebit.ADRESSES_MAX; i++) {
			limite.autoriser("10.0." + i, 0);
		}
		assertThat(limite.taille()).isEqualTo(LimiteDeDebit.ADRESSES_MAX + 1);

		limite.autoriser("203.0.113.7", MINUTE);

		assertThat(limite.taille()).isEqualTo(1);
	}

}
