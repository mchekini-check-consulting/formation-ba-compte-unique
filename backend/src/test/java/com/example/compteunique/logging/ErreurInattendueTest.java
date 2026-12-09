package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CU-543 scénario 3, côté serveur de bout en bout : un bug inattendu pendant une requête donne une seule ligne error
 * dans « Logs métier » (couche controller), avec le code 500 réel (pas 200), la route sans ses valeurs, le type
 * d'erreur et l'identifiant de demande.
 */
class ErreurInattendueTest {

	@RestController
	static class VersementDeTest {

		@PostMapping("/versements-libres/{id}/signature")
		public void signer(@PathVariable String id) {
			throw new IllegalStateException("bug");
		}

	}

	private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new VersementDeTest())
			.addFilters(new IdentifiantDemandeFilter())
			.addInterceptors(new RequestLoggingInterceptor())
			.build();

	@Test
	@DisplayName("Bug inattendu : une ligne error, code 500, route modèle, type d'erreur et identifiant de demande")
	void bugInattenduVisibleCommeUneErreur() {
		try (CaptureLogs logs = CaptureLogs.de(RequestLoggingInterceptor.class)) {
			assertThatThrownBy(() -> mockMvc.perform(post("/versements-libres/3f2a/signature")
					.header(IdentifiantDemandeFilter.EN_TETE, "demande-42")))
					.hasRootCauseInstanceOf(IllegalStateException.class);

			assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
				assertThat(ligne.niveau()).isEqualTo("ERROR");
				assertThat(ligne.message()).isEqualTo("erreur inattendue");
				assertThat(ligne.mdc()).containsEntry("layer", "controller")
						.containsEntry("status", "500")
						.containsEntry("route", "/versements-libres/{id}/signature")
						.containsEntry("err", "IllegalStateException")
						.containsEntry(IdentifiantDemandeFilter.CLE_MDC, "demande-42");
				assertThat(ligne.mdc().values()).noneMatch(valeur -> valeur.contains("3f2a"));
			});
		}
	}

}
