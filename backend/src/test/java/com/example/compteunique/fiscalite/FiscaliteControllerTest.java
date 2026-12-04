package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.SaisieRefusee;
import com.example.compteunique.fiscalite.Fiscalite.Vue;

// PER-08 (CU-315) : routes /situation-fiscale et codes HTTP des refus.
class FiscaliteControllerTest {

	private final Fiscalite service = mock(Fiscalite.class);
	private final FiscaliteController routes = new FiscaliteController(service);

	@Test
	@DisplayName("Routes : situation et saisie transmises au service")
	void routes() {
		Vue vue = mock(Vue.class);
		Saisie saisie = new Saisie("5000", 2026, 30);
		when(service.situation("jeton")).thenReturn(vue);
		when(service.saisir("jeton", saisie)).thenReturn(vue);

		assertThat(routes.situation("jeton")).isSameAs(vue);
		assertThat(routes.saisir("jeton", saisie)).isSameAs(vue);
	}

	@Test
	@DisplayName("Refus : saisie 400 avec le message par champ ; interrupteur 409 ; sans session 401 ; sans compte 404")
	void refus() {
		var saisie = routes.saisieRefusee(new SaisieRefusee(Map.of("plafondEuros", Fiscalite.MESSAGE_PLAFOND)));
		assertThat(saisie.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(saisie.getBody().message()).isEqualTo("Saisissez le montant indiqué sur votre avis d'imposition");
		assertThat(saisie.getBody().champs()).containsEntry("plafondEuros", Fiscalite.MESSAGE_PLAFOND);

		var indisponible = routes.refus(new DemandeRefusee(HttpStatus.CONFLICT, Fiscalite.INDISPONIBLE));
		assertThat(indisponible.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(indisponible.getBody().message()).isEqualTo(Fiscalite.INDISPONIBLE);
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
