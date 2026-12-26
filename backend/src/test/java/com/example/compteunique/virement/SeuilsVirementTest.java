package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.virement.SeuilAtteint.Seuil;

/** CU-707 : seuils du jour, de la semaine et du mois, bornes comprises, heure de Paris. */
class SeuilsVirementTest {

	private record Execute(OffsetDateTime le, long centimes) {
	}

	private final VirementRepository virements = mock(VirementRepository.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final List<Execute> executes = new ArrayList<>();
	private final SeuilsVirement seuils = new SeuilsVirement(virements, fonctionnalites, 1_000_000, 5_000_000, 20_000_000);

	@BeforeEach
	void contexte() {
		when(fonctionnalites.etats()).thenReturn(Map.of("gros-virements", true));
		when(virements.totalDepuis(any(), any())).thenAnswer(a -> executes.stream()
				.filter(e -> !e.le().isBefore(a.<OffsetDateTime>getArgument(1))).mapToLong(Execute::centimes).sum());
	}

	private void execute(String le, long euros) {
		executes.add(new Execute(OffsetDateTime.parse(le), euros * 100));
	}

	private Optional<SeuilAtteint> demander(String le, long centimes) {
		return seuils.atteint(5L, centimes, OffsetDateTime.parse(le), HttpStatus.UNPROCESSABLE_CONTENT, false);
	}

	private static Optional<Seuil> seuil(Optional<SeuilAtteint> atteint) {
		return atteint.map(SeuilAtteint::getSeuil);
	}

	@ParameterizedTest
	@DisplayName("Bornes : un centime sous le seuil passe, le seuil exact bloque")
	@CsvSource({ "0, 0, 999999,", "0, 0, 1000000, JOUR", "4500000, 0, 499999,", "4500000, 0, 500000, SEMAINE",
			"0, 19500000, 499999,", "0, 19500000, 500000, MOIS" })
	void bornes(long semaine, long mois, long demande, Seuil attendu) {
		// Jeudi 17/12/2026 ; mardi de la même semaine ; début du mois.
		executes.add(new Execute(OffsetDateTime.parse("2026-12-15T10:00:00+01:00"), semaine));
		executes.add(new Execute(OffsetDateTime.parse("2026-12-02T10:00:00+01:00"), mois));
		assertThat(seuil(demander("2026-12-17T10:00:00+01:00", demande))).isEqualTo(Optional.ofNullable(attendu));
	}

	@Test
	@DisplayName("9 000 € puis 9 000 € le même jour : bloqué à 18 000 €, avec le texte de l'écran ; le lendemain : accepté")
	void decoupes() {
		execute("2026-12-17T09:00:00+01:00", 9_000);
		SeuilAtteint atteint = demander("2026-12-17T10:00:00+01:00", 900_000).orElseThrow();
		assertThat(atteint.getMessage().replace('\u00a0', ' ')).isEqualTo("Avec ce virement, vos virements du jour atteignent "
				+ "18 000 €. À partir de 10 000 € par jour, votre conseiller doit donner son accord.");
		assertThat(demander("2026-12-18T00:00:00+01:00", 900_000)).isEmpty();
		assertThat(demander("2026-12-17T23:59:59+01:00", 900_000)).isPresent();
		assertThat(SeuilAtteint.euros(1_000_050).replace('\u00a0', ' ')).isEqualTo("10 000,50 €");
	}

	@Test
	@DisplayName("5 virements de 9 000 € du lundi au vendredi, puis 9 000 € : bloqué jusqu'au dimanche 23 h 59, accepté le lundi 0 h")
	void semaine() {
		for (int jour = 14; jour <= 18; jour++) {
			execute("2026-12-" + jour + "T10:00:00+01:00", 9_000);
		}
		assertThat(seuil(demander("2026-12-19T10:00:00+01:00", 900_000))).contains(Seuil.SEMAINE);
		assertThat(seuil(demander("2026-12-20T23:59:00+01:00", 900_000))).contains(Seuil.SEMAINE);
		assertThat(demander("2026-12-21T00:00:00+01:00", 900_000)).isEmpty();
	}

	@Test
	@DisplayName("195 000 € dans le mois, puis 5 000 € : bloqué le 31, accepté le 1er")
	void mois() {
		execute("2027-01-04T10:00:00+01:00", 195_000);
		assertThat(seuil(demander("2027-01-31T23:59:00+01:00", 500_000))).contains(Seuil.MOIS);
		assertThat(demander("2027-02-01T00:00:00+01:00", 500_000)).isEmpty();
	}

	@Test
	@DisplayName("Heure de Paris : 23 h 30 UTC est déjà le lendemain ; la journée du changement d'heure commence à 0 h de Paris")
	void heureDeParis() {
		execute("2026-12-17T22:30:00Z", 9_000);
		assertThat(demander("2026-12-17T23:30:00Z", 900_000)).isEmpty();
		// Dimanche 28/03/2027, passage à l'heure d'été : 0 h = +01:00, le soir = +02:00.
		executes.clear();
		execute("2027-03-27T23:00:00Z", 9_000);
		assertThat(seuil(demander("2027-03-28T23:59:00+02:00", 900_000))).contains(Seuil.JOUR);
		// Dimanche 25/10/2026, passage à l'heure d'hiver : journée de 25 heures.
		executes.clear();
		execute("2026-10-24T22:00:00Z", 9_000);
		assertThat(seuil(demander("2026-10-25T23:59:00+01:00", 900_000))).contains(Seuil.JOUR);
	}

	@Test
	@DisplayName("Interrupteur désactivé : aucun seuil, comme aujourd'hui")
	void desactive() {
		when(fonctionnalites.etats()).thenReturn(Map.of("gros-virements", false));
		assertThat(demander("2026-12-17T10:00:00+01:00", 100_000_000)).isEmpty();
	}

}
