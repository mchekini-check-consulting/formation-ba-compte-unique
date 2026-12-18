package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.patrimoine.Patrimoine.Vue;

class PatrimoineControllerTest {

	private final Patrimoine patrimoine = mock(Patrimoine.class);
	private final PatrimoineController controleur = new PatrimoineController(patrimoine);

	@Test
	@DisplayName("GET /patrimoine : vue de la cliente de la session ; 401 sans session ; 404 interrupteur désactivé")
	void lire() {
		Vue vue = new Vue(List.of(), null, List.of());
		when(patrimoine.lire("jeton")).thenReturn(vue);

		assertThat(controleur.lire("jeton")).isSameAs(vue);
		assertThat(controleur.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(controleur.inactif().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
