package com.example.compteunique.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

// PO 04/12/2026 (suivi, « Versé le … · investi le … ») : ordre d'origine d'un événement « ordre exécuté ».
class OrdresExecutesTest {

	private final ExecutionOrdreRepository depot = mock(ExecutionOrdreRepository.class);
	private final OrdresExecutes service = new OrdresExecutes(depot);

	private static ExecutionOrdre execution(UUID evenement, UUID ordre) {
		ExecutionOrdre execution = new ExecutionOrdre();
		ReflectionTestUtils.setField(execution, "evenementId", evenement);
		ReflectionTestUtils.setField(execution, "ordreId", ordre);
		return execution;
	}

	@Test
	@DisplayName("Événement connu → son ordre ; événement inconnu (reprise de test) → absent de la réponse")
	void ordresDesEvenements() {
		UUID evenement = UUID.randomUUID();
		UUID ordre = UUID.randomUUID();
		UUID inconnu = UUID.randomUUID();
		when(depot.findByEvenementIdIn(Set.of(evenement, inconnu))).thenReturn(List.of(execution(evenement, ordre)));

		assertThat(service.ordresDesEvenements(Set.of(evenement, inconnu))).containsExactlyEntriesOf(
				Map.of(evenement, ordre));
	}

	@Test
	@DisplayName("Aucun événement : aucune lecture en base")
	void aucunEvenement() {
		assertThat(service.ordresDesEvenements(Set.of())).isEmpty();
		verifyNoInteractions(depot);
	}

}
