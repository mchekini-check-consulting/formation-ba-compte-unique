package com.example.compteunique.livreta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

// CU-34 : copie de la convention signée conservée dans « Mes documents » : texte signé, conditions particulières du
// jour de la signature et horodatage, en heure de Paris.
class ConventionLivretATest {

	@Test
	void copieSigneeAvecLesConditionsDuJourDeLaSignature() {
		String copie = ConventionLivretA.copieSignee("LA-1234ABCD", 15_050L,
				OffsetDateTime.of(2026, 12, 1, 9, 5, 0, 0, ZoneOffset.UTC),
				OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC));

		assertThat(copie).startsWith(ConventionLivretA.TEXTE)
				.contains("Conditions particulières")
				.contains("Livret A n° LA-1234ABCD")
				.contains("Versement initial : 150,50 €, débité de votre compte courant Hi-Tech Bank")
				.contains("Taux en vigueur à la signature : 1,70 % net par an")
				.contains("Plafond des versements : 22 950 €")
				.contains("Attestation de non-détention d'un autre Livret A : donnée le 01/12/2026 à 10 h 05")
				.contains("Signée électroniquement par code SMS le 02/12/2026 à 11 h 00 (heure de Paris).");
	}

}
