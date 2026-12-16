package com.example.compteunique.catalogue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/** TECH-18 : requêtes du journal du batch sur une liste en mémoire (tests unitaires). */
final class JournauxEnMemoire {

	private JournauxEnMemoire() {
	}

	static void brancher(JournalBatchRepository journaux, List<JournalBatch> base) {
		when(journaux.save(any())).thenAnswer(appel -> {
			JournalBatch ligne = appel.getArgument(0);
			if (!base.contains(ligne)) {
				base.add(ligne);
			}
			return ligne;
		});
		when(journaux.existsByDateMetierAndStatut(any(), any())).thenAnswer(appel -> base.stream()
				.anyMatch(du(appel.getArgument(0)).and(j -> j.getStatut() == appel.getArgument(1))));
		when(journaux.existsByDateMetierAndDeclenchementAndStatut(any(), any(), any())).thenAnswer(appel -> base
				.stream()
				.anyMatch(du(appel.getArgument(0)).and(j -> j.getDeclenchement() == appel.getArgument(1)
						&& j.getStatut() == appel.getArgument(2))));
		when(journaux.existsByDateMetierAndDeclenchementIn(any(), anyCollection())).thenAnswer(appel -> base.stream()
				.anyMatch(du(appel.getArgument(0))
						.and(j -> ((Collection<?>) appel.getArgument(1)).contains(j.getDeclenchement()))));
		when(journaux.findFirstByDateMetierAndDeclenchementInOrderByIdDesc(any(), anyCollection()))
				.thenAnswer(appel -> base.reversed().stream()
						.filter(du(appel.getArgument(0))
								.and(j -> ((Collection<?>) appel.getArgument(1)).contains(j.getDeclenchement())))
						.findFirst());
		when(journaux.findTop20ByOrderByIdDesc()).thenAnswer(appel -> base.reversed());
	}

	private static Predicate<JournalBatch> du(LocalDate jour) {
		return j -> j.getDateMetier().equals(jour);
	}

}
