package com.example.compteunique.arbitrage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.arbitrage.Arbitrages.Demande;
import com.example.compteunique.arbitrage.Arbitrages.Preparation;
import com.example.compteunique.arbitrage.Arbitrages.Vue;
import com.example.compteunique.beneficiaire.DemandeRefusee;

// AV-08 / PER-12 : routes /arbitrages et codes HTTP des refus.
class ArbitragesControllerTest {

	private final Arbitrages service = mock(Arbitrages.class);
	private final ArbitragesController routes = new ArbitragesController(service);

	@Test
	@DisplayName("Routes : préparation, récapitulatif et validation transmis au service")
	void routes() {
		Preparation preparation = mock(Preparation.class);
		Vue recap = mock(Vue.class);
		Vue confirmation = mock(Vue.class);
		Demande demande = new Demande(UUID.randomUUID(), "AV-1", "FONDS_EUROS", "QZ0000000017", BigDecimal.TEN, false);
		when(service.preparer("jeton", "AV-1")).thenReturn(preparation);
		when(service.recapituler("jeton", demande)).thenReturn(recap);
		when(service.demander("jeton", demande)).thenReturn(confirmation);

		assertThat(routes.preparer("jeton", "AV-1")).isSameAs(preparation);
		assertThat(routes.recapituler("jeton", demande)).isSameAs(recap);
		assertThat(routes.demander("jeton", demande)).isSameAs(confirmation);
	}

	@Test
	@DisplayName("Refus : statut et message du service ; sans session 401 ; sans compte courant 404")
	void refus() {
		var refus = routes.refus(new DemandeRefusee(HttpStatus.FORBIDDEN, Arbitrages.CONTRAT_INACCESSIBLE));
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus.getBody().message()).isEqualTo("Ce contrat n'est pas accessible.");
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
