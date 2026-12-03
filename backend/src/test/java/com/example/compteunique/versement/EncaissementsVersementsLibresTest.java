package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.versement.VersementLibreRepository.Encaissement;

// Suivi (PO 03/12/2026, « Versé le … ») : date d'encaissement des versements libres signés, par ordre créé.
class EncaissementsVersementsLibresTest {

	private final VersementLibreRepository depot = mock(VersementLibreRepository.class);
	private final EncaissementsVersementsLibres service = new EncaissementsVersementsLibres(depot);

	private static Encaissement encaissement(UUID ordre, LocalDate date) {
		Encaissement e = mock(Encaissement.class);
		when(e.getOrdreId()).thenReturn(ordre);
		when(e.getDateEncaissement()).thenReturn(date);
		return e;
	}

	@Test
	@DisplayName("Chaque ordre d'un versement signé donne la date d'encaissement de sa fiche")
	void parOrdre() {
		UUID ordre1 = UUID.randomUUID();
		UUID ordre2 = UUID.randomUUID();
		LocalDate le30 = LocalDate.of(2026, 11, 30);
		List<Encaissement> lignes = List.of(encaissement(ordre1, le30), encaissement(ordre2, le30));
		when(depot.encaissements("AV-1")).thenReturn(lignes);

		assertThat(service.parOrdre("AV-1")).isEqualTo(Map.of(ordre1, le30, ordre2, le30));
	}

}
