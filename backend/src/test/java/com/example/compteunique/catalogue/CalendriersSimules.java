package com.example.compteunique.catalogue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.example.compteunique.datemetier.DateMetier;

/** TECH-18 : calendrier de la Bourse en mémoire pour les tests unitaires (jours non ouvrés donnés). */
public final class CalendriersSimules {

	private CalendriersSimules() {
	}

	/** Du lundi au vendredi, sauf les jours donnés. */
	public static CalendrierBourse avec(LocalDate... joursNonOuvres) {
		List<JourFerme> base = new ArrayList<>();
		for (LocalDate jour : joursNonOuvres) {
			base.add(new JourFerme(jour, "Jour non ouvré", OffsetDateTime.now()));
		}
		return enMemoire(base, mock(DateMetier.class));
	}

	static CalendrierBourse enMemoire(List<JourFerme> base, DateMetier dateMetier) {
		JourFermeRepository jours = mock(JourFermeRepository.class);
		when(jours.existsByJour(any())).thenAnswer(appel -> base.stream()
				.anyMatch(j -> j.getJour().equals(appel.getArgument(0))));
		when(jours.existsByJourBetween(any(), any())).thenAnswer(appel -> base.stream()
				.anyMatch(j -> !j.getJour().isBefore(appel.getArgument(0))
						&& !j.getJour().isAfter(appel.getArgument(1))));
		when(jours.findAllByOrderByJour()).thenAnswer(appel -> base.stream()
				.sorted(Comparator.comparing(JourFerme::getJour)).toList());
		when(jours.save(any())).thenAnswer(appel -> {
			base.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(jours.deleteByJour(any())).thenAnswer(appel -> base.removeIf(j -> j.getJour()
				.equals(appel.getArgument(0))) ? 1L : 0L);
		return new CalendrierBourse(jours, dateMetier);
	}

}
