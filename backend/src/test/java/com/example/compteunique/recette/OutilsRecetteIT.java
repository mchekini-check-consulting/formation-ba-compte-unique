package com.example.compteunique.recette;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.conformite.ServiceSanctions;

// Partie A : chaque service /test/... répond sans session. B2 et migration V42 contre un vrai PostgreSQL.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OutilsRecetteIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;

	@MockitoBean
	private ServiceSanctions sanctions;

	@ParameterizedTest
	@ValueSource(strings = { "/test/journal", "/test/ppe", "/test/gestion", "/test/gestion/frais",
			"/test/gestion/signalements", "/test/livret-a/identite", "/test/ordres", "/test/ordres/positions",
			"/test/execution", "/test/evenements", "/test/alertes", "/test/catalogue/journal", "/test/date-metier",
			"/test/verification-beneficiaire", "/test/journal-securite", "/test/virements-entrants" })
	@DisplayName("Aucune session : la page de test répond")
	void sansSession(String adresse) throws Exception {
		http.perform(get(adresse)).andExpect(status().is2xxSuccessful());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/test/livret-a", "/test/virements", "/test/controle-ppe", "/test/adequation" })
	@DisplayName("Aucune session : cliente désignée par son identifiant, 404 avec un message s'il est inconnu")
	void parIdentifiant(String adresse) throws Exception {
		http.perform(get(adresse).param("identifiant", "00000000")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Aucune cliente")));
	}

	@Test
	@DisplayName("CU-467 : grille modifiée puis « Revenir aux valeurs par défaut », journal avant / après")
	void grilleEtValeursParDefaut() throws Exception {
		http.perform(put("/test/gestion/quotas/DYNAMIQUE")
				.contentType("application/json").content("{\"partMinNonCotePct\": 10}")).andExpect(status().isOk());
		http.perform(get("/test/gestion")).andExpect(jsonPath("$.quotas[2].partMinNonCotePct").value(10));
		http.perform(get("/test/journal")).andExpect(jsonPath("$[0].avant").value("non coté 8.00 %, fonds en euros 0.00 %"))
				.andExpect(jsonPath("$[0].apres").value("non coté 10 %, fonds en euros 0.00 %"));

		http.perform(post("/test/gestion/valeurs-par-defaut")).andExpect(status().isOk())
				.andExpect(jsonPath("$.quotas[2].partMinNonCotePct").value(8))
				.andExpect(jsonPath("$.grille[0].defautFaibleRisquePct").exists());
	}

}
