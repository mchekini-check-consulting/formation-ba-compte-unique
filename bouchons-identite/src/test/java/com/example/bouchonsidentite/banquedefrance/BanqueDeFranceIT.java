package com.example.bouchonsidentite.banquedefrance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// CU-373 contre un vrai PostgreSQL (migrations Flyway comprises), par les vraies adresses HTTP :
// la testeuse choisit « incident » pour une personne (critère 1), la consultation est inscrite au journal de test
// et marquée « simulée » (critère 2), sans aucune donnée d'identité. make test-integration ; Docker requis.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BanqueDeFranceIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ConsultationBanqueDeFranceRepository consultations;

	private static String personne(String demandeId, String cas) {
		return """
				{"demandeId":"%s","nom":"Cliente-A","prenoms":"Test","dateNaissance":"1990-05-14","casDeTest":%s}"""
				.formatted(demandeId, cas == null ? "null" : "\"" + cas + "\"");
	}

	@Test
	void incidentChoisiPuisJournalDeTest() throws Exception {
		mvc.perform(post("/banque-de-france/consultations").contentType(MediaType.APPLICATION_JSON)
				.content(personne("credit-it", "INCIDENT"))).andExpect(status().isOk())
				.andExpect(jsonPath("$.resultat").value("INCIDENT_DE_PAIEMENT"))
				.andExpect(jsonPath("$.simulee").value(true))
				.andExpect(jsonPath("$.message").value("Incident de paiement"));
		mvc.perform(post("/banque-de-france/consultations").contentType(MediaType.APPLICATION_JSON)
				.content(personne("credit-it", null))).andExpect(status().isOk())
				.andExpect(jsonPath("$.resultat").value("AUCUN_INCIDENT"));
		mvc.perform(post("/banque-de-france/consultations").contentType(MediaType.APPLICATION_JSON)
				.content(personne("autre-credit", "INDISPONIBLE"))).andExpect(status().isOk())
				.andExpect(jsonPath("$.resultat").value("INDISPONIBLE"));

		mvc.perform(get("/banque-de-france/consultations").param("demandeId", "credit-it"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(jsonPath("$[*].simulee").value(everyItem(
						is(true))))
				.andExpect(jsonPath("$[*].casDeTest").value(containsInAnyOrder(
						"INCIDENT", "SANS_INCIDENT")));
		mvc.perform(get("/banque-de-france/consultations")).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3));

		assertThat(consultations.findAll()).allSatisfy(trace -> assertThat(trace.isSimulee()).isTrue());
	}

	@Test
	void demandeIncompleteRefuseeSansTrace() throws Exception {
		mvc.perform(post("/banque-de-france/consultations").contentType(MediaType.APPLICATION_JSON)
				.content("{\"demandeId\":\"incomplete\",\"casDeTest\":\"INCIDENT\"}"))
				.andExpect(status().isBadRequest());
		assertThat(consultations.findByDemandeIdOrderByConsulteLeDescIdDesc("incomplete")).isEmpty();
	}

}
