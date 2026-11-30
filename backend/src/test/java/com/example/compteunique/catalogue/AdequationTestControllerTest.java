package com.example.compteunique.catalogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;

// CU-491 : page /test/adequation.
class AdequationTestControllerTest {

	@Test
	@DisplayName("Profil prudent : rapport enregistré, 31 supports, niveau maximum 3")
	void rapports() {
		UUID cliente = UUID.randomUUID();
		RapportAdequationRepository base = mock(RapportAdequationRepository.class);
		CompteService comptes = mock(CompteService.class);
		CatalogueService catalogue = mock(CatalogueService.class);
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(comptes.compteParIdentifiant("29559120")).thenReturn(compte);
		String supports = IntStream.rangeClosed(1, 31).mapToObj(i -> "ISIN" + i).collect(Collectors.joining("|"));
		when(base.findTop50ByCustomerIdOrderByIdDesc(cliente)).thenReturn(List.of(
				new RapportAdequation(cliente, Produit.PER, "PRUDENT", supports, OffsetDateTime.parse("2026-11-30T12:00:00Z")),
				new RapportAdequation(cliente, Produit.AV, "PRUDENT", "", OffsetDateTime.parse("2026-11-29T12:00:00Z"))));
		IntStream.rangeClosed(1, 30).forEach(i -> when(catalogue.support("ISIN" + i)).thenReturn(Optional.of(
				new SupportUc("ISIN" + i, "Support " + i, "OPCVM", "Actions", "PER", 1 + i % 3, true, BigDecimal.ONE, false,
						BigDecimal.TEN, LocalDate.of(2026, 11, 25), "EUR", "quotidienne", "aucun", "Gestion"))));
		AdequationTestController routes = new AdequationTestController(base, comptes, catalogue);

		var rapports = routes.rapports("29559120");

		assertThat(rapports.getFirst()).satisfies(r -> {
			assertThat(r.nombre()).isEqualTo(31);
			assertThat(r.niveauMaximum()).isEqualTo(3);
			assertThat(r.profil()).isEqualTo("PRUDENT");
			assertThat(r.produit()).isEqualTo(Produit.PER);
			assertThat(r.proposeLe()).isEqualTo(OffsetDateTime.parse("2026-11-30T13:00:00+01:00"));
			assertThat(r.supports().getLast().nom()).isNull();
		});
		assertThat(rapports.getLast().nombre()).isZero();
		assertThat(rapports.getLast().niveauMaximum()).isNull();
		assertThat(routes.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
