package com.example.compteunique.livreta;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

// CU-37 : règle des quinzaines du Livret A.
class InteretsLivretATest {

	// Une somme rapporte à partir du 1er ou du 16 qui suit le versement.
	@ParameterizedTest
	@CsvSource({ "2026-03-04, 2026-03-16", "2026-03-15, 2026-03-16", "2026-03-16, 2026-04-01",
			"2026-03-01, 2026-03-16", "2026-12-31, 2027-01-01" })
	void quinzaineSuivante(LocalDate jour, LocalDate attendu) {
		assertEquals(attendu, InteretsLivretA.quinzaineSuivante(jour));
	}

	// 1 240,50 € à 1,70 % : 87,86 centimes par quinzaine, arrondi au centime sur le total.
	@ParameterizedTest
	@CsvSource({
			// Versé le 4 décembre : rapporte à partir du 16 décembre, rien d'acquis le 9 décembre.
			"2026-12-04, 2026-12-09, 0",
			// Quinzaine du 16 décembre pas encore terminée le 31 décembre.
			"2026-12-04, 2026-12-31, 0",
			// 16/03 et 01/04 terminées le 16 avril ; celle du 16 avril ne l'est pas.
			"2026-03-04, 2026-04-16, 176", "2026-03-04, 2026-04-15, 88",
			// Versé l'année précédente : seules les quinzaines depuis le 1er janvier comptent.
			"2025-06-10, 2026-02-01, 176", "2025-06-10, 2026-01-15, 0",
			// Le 1er janvier, le compteur repart de zéro ; le 31 décembre, 23 quinzaines sont terminées (la dernière
			// se termine le soir du 31).
			"2025-06-10, 2027-01-01, 0", "2025-12-20, 2026-12-31, 2021" })
	void acquisDepuisLe1erJanvier(LocalDate mouvement, LocalDate aujourdhui, long attendu) {
		assertEquals(attendu, InteretsLivretA.acquisCentimes(124_050L, 1.7, mouvement, aujourdhui));
	}

}
