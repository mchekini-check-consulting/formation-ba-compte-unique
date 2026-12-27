package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.example.compteunique.datemetier.DateMetier;

/** CU-707 : 2 jours ouvrés, jours fériés légaux compris. */
class JoursOuvresConseillerTest {

	@ParameterizedTest
	@DisplayName("Vendredi 10 h -> mardi 10 h ; week-end, fériés et changement d'heure")
	@CsvSource({ "2027-01-08T10:00, 2027-01-12T10:00", "2027-01-09T15:00, 2027-01-12T15:00",
			"2026-12-24T10:00, 2026-12-29T10:00", "2026-12-31T10:00, 2027-01-05T10:00",
			"2027-03-25T10:00, 2027-03-30T10:00", "2027-01-11T10:00, 2027-01-13T10:00" })
	void deuxJoursOuvres(LocalDateTime depuis, LocalDateTime attendu) {
		assertThat(JoursOuvresConseiller.ajouter(depuis.atZone(DateMetier.PARIS).toOffsetDateTime(), 2)
				.atZoneSameInstant(DateMetier.PARIS).toLocalDateTime()).isEqualTo(attendu);
	}

	@ParameterizedTest
	@DisplayName("Les 11 jours fériés légaux de 2027, dont lundi de Pâques, Ascension et lundi de Pentecôte")
	@ValueSource(strings = { "2027-01-01", "2027-03-29", "2027-05-01", "2027-05-06", "2027-05-08", "2027-05-17", "2027-07-14",
			"2027-08-15", "2027-11-01", "2027-11-11", "2027-12-25" })
	void feries(LocalDate jour) {
		assertThat(JoursOuvresConseiller.ouvre(jour)).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "2024, 2024-03-31", "2025, 2025-04-20", "2026, 2026-04-05", "2027, 2027-03-28", "2038, 2038-04-25" })
	void paques(int annee, LocalDate attendu) {
		assertThat(JoursOuvresConseiller.paques(annee)).isEqualTo(attendu);
	}

}
