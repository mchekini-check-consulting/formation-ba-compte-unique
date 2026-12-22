package com.example.compteunique.rachat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.rachat.Rachats.Demande;
import com.example.compteunique.rachat.Rachats.Preparation;
import com.example.compteunique.rachat.Rachats.Vue;
import com.example.compteunique.rachat.RachatsController.DemandeSignature;

// AV-11 (CU-340) : routes /rachats et codes HTTP des refus.
class RachatsControllerTest {

	private final Rachats service = mock(Rachats.class);
	private final RachatsControles controles = mock(RachatsControles.class);
	private final RachatsController routes = new RachatsController(service, controles);

	@Test
	@DisplayName("Routes : préparation, saisie, code et signature transmis au service")
	void routes() {
		UUID id = UUID.randomUUID();
		Preparation preparation = mock(Preparation.class);
		Vue recap = mock(Vue.class);
		Vue code = mock(Vue.class);
		Vue signe = mock(Vue.class);
		Demande demande = new Demande(id, "AV-1", BigDecimal.TEN, null, null);
		when(service.preparer("jeton", "AV-1")).thenReturn(preparation);
		when(service.saisir("jeton", demande)).thenReturn(recap);
		when(controles.envoyerCode("jeton", id)).thenReturn(code);
		when(service.signer("jeton", id, "123456")).thenReturn(signe);

		assertThat(routes.preparer("jeton", "AV-1")).isSameAs(preparation);
		assertThat(routes.saisir("jeton", demande)).isSameAs(recap);
		assertThat(routes.code("jeton", id)).isSameAs(code);
		assertThat(routes.signature("jeton", id, new DemandeSignature("123456"))).isSameAs(signe);
		routes.signature("jeton", id, null);
		verify(service).signer("jeton", id, null);
	}

	@Test
	@DisplayName("Refus : statut et message du service ; sans session 401 ; sans compte courant 404")
	void refus() {
		var refus = routes.refus(new DemandeRefusee(HttpStatus.FORBIDDEN, Rachats.CONTRAT_INACCESSIBLE));
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus.getBody().message()).isEqualTo("Ce contrat n'est pas accessible.");
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
