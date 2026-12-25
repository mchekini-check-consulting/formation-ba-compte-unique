package com.example.compteunique.suivi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.suivi.SuiviEpargne.ContratRefuse;
import com.example.compteunique.suivi.SuiviEpargne.Valorisation;

// AV-09 (CU-334) / PER-10 (CU-317) : routes /suivi (cliente connectée, lecture seule).
class SuiviControllerTest {

	private final SuiviEpargne suivi = mock(SuiviEpargne.class);
	private static final OffsetDateTime OUVERTURE = OffsetDateTime.parse("2026-11-20T10:00:00+01:00");

	private final SuiviController routes = new SuiviController(suivi);

	@Test
	@DisplayName("GET /suivi/contrats : valeur de chaque contrat de la cliente connectée")
	void valorisations() {
		List<Valorisation> valeurs = List.of(
				new Valorisation("AV-1", Produit.AV, OUVERTURE, new BigDecimal("1100.00"), LocalDate.of(2026, 12, 2)));
		when(suivi.valorisations("jeton")).thenReturn(valeurs);
		assertThat(routes.contrats("jeton")).isEqualTo(valeurs);
		SuiviEpargne.Detail detail = mock(SuiviEpargne.Detail.class);
		when(suivi.detail("jeton", "AV-1")).thenReturn(detail);
		assertThat(routes.detail("jeton", "AV-1")).isSameAs(detail);
	}

	@Test
	@DisplayName("PO (sécurité) : contrat d'une autre cliente → 403 avec message ; sans session → 401 ; sans compte → 404")
	void refus() {
		var refus = routes.refuse(new ContratRefuse());
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus.getBody().message()).isEqualTo("Ce contrat n'est pas accessible.");
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		when(suivi.detail("jeton", "AV-AUTRE")).thenThrow(new ContratRefuse());
		assertThatThrownBy(() -> routes.detail("jeton", "AV-AUTRE"))
				.isInstanceOf(ContratRefuse.class);
	}


}
