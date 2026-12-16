package com.example.compteunique.catalogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CalendrierBourse.CalendrierInvalide;
import com.example.compteunique.catalogue.CalendrierBourse.JourNonOuvreVue;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;

// TECH-18 : calendrier des jours non ouvrés de la Bourse et sa rubrique de la page /test/parametres.
class CalendrierBourseTest {

	private static final LocalDate NOEL = LocalDate.of(2026, 12, 25);

	private final DateMetier dateMetier = mock(DateMetier.class);
	private final List<JourFerme> base = new ArrayList<>();
	private final CalendrierBourse calendrier = CalendriersSimules.enMemoire(base, dateMetier);
	private final JournalRecette recette = mock(JournalRecette.class);
	private final CalendrierTestController routes = new CalendrierTestController(calendrier, recette);

	@BeforeEach
	void maintenant() {
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 16, 10, 0, 0, 0, DateMetier.PARIS));
		base.add(new JourFerme(NOEL, "Noël", OffsetDateTime.now()));
		base.add(new JourFerme(LocalDate.of(2026, 12, 26), "Lendemain de Noël", OffsetDateTime.now()));
	}

	@Test
	@DisplayName("Jours ouvrés : du lundi au vendredi, sauf les jours du calendrier")
	void joursOuvres() {
		assertThat(calendrier.estOuvre(LocalDate.of(2026, 12, 24))).isTrue();
		assertThat(calendrier.estOuvre(NOEL)).isFalse();
		assertThat(calendrier.estOuvre(LocalDate.of(2026, 12, 27))).isFalse(); // dimanche
		assertThat(calendrier.joursOuvresPrecedents(LocalDate.of(2026, 12, 29), 3)).containsExactly(
				LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 28));
		assertThat(calendrier.joursOuvresPrecedents(LocalDate.of(2026, 12, 29), 0)).isEmpty();
	}

	@Test
	@DisplayName("Année vide : vrai seulement si aucun jour non ouvré n'est prévu cette année-là")
	void anneeVide() {
		assertThat(calendrier.anneeVide(2026)).isFalse();
		assertThat(calendrier.anneeVide(2027)).isTrue();
	}

	@Test
	@DisplayName("Page de test : lire, ajouter et retirer un jour (journal de recette) ; le calendrier s'applique tout "
			+ "de suite")
	void lireAjouterRetirer() {
		LocalDate premierJanvier = LocalDate.of(2027, 1, 1);

		assertThat(routes.lire()).extracting(JourNonOuvreVue::jour).containsExactly(NOEL, LocalDate.of(2026, 12, 26));
		assertThat(routes.ajouter(new JourNonOuvreVue(premierJanvier, "  Jour de l'an "))).isEqualTo(
				new JourNonOuvreVue(premierJanvier, "Jour de l'an"));
		assertThat(calendrier.estOuvre(premierJanvier)).isFalse();
		verify(recette).enregistrer("/test/parametres", "Jour non ouvré", null, "2027-01-01 Jour de l'an");

		assertThat(routes.retirer(premierJanvier).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(calendrier.estOuvre(premierJanvier)).isTrue();
		verify(recette).enregistrer("/test/parametres", "Jour non ouvré", "2027-01-01", null);
		assertThat(routes.retirer(premierJanvier).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("Page de test : refus clairs (400) pour une date absente, un libellé vide ou trop long, un doublon")
	void refus() {
		assertThatThrownBy(() -> calendrier.ajouter(null, "Noël")).isInstanceOf(CalendrierInvalide.class)
				.hasMessage("Indiquez la date du jour non ouvré.");
		assertThatThrownBy(() -> calendrier.ajouter(LocalDate.of(2027, 1, 1), " "))
				.isInstanceOf(CalendrierInvalide.class);
		assertThatThrownBy(() -> calendrier.ajouter(LocalDate.of(2027, 1, 1), null))
				.isInstanceOf(CalendrierInvalide.class);
		assertThatThrownBy(() -> calendrier.ajouter(LocalDate.of(2027, 1, 1), "x".repeat(61)))
				.hasMessage("Le libellé fait 60 caractères au plus.");
		assertThatThrownBy(() -> calendrier.ajouter(NOEL, "Noël")).hasMessage("Ce jour est déjà dans le calendrier.");
		assertThat(calendrier.retirer(null)).isFalse();

		var reponse = routes.invalide(new CalendrierInvalide("Ce jour est déjà dans le calendrier."));
		assertThat(reponse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(reponse.getBody().message()).isEqualTo("Ce jour est déjà dans le calendrier.");
		verify(recette, never()).enregistrer(any(), any(), any(), any());
	}

}
