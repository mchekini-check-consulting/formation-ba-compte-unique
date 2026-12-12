package com.example.bouchonsidentite.banquedefrance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

// CU-373 : application démarrée avec le réglage de preprod et de prod (BOUCHON_BANQUE_DE_FRANCE_ACTIF=false) :
// aucune consultation simulée possible (404) et rien n'est inscrit au journal. make test-integration ; Docker requis.
@SpringBootTest(properties = "app.bouchon-banque-de-france.actif=false")
@AutoConfigureMockMvc
@Testcontainers
class BouchonBanqueDeFranceDesactiveIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ConsultationBanqueDeFranceRepository consultations;

	@Test
	void aucuneConsultationPossible() throws Exception {
		mvc.perform(post("/banque-de-france/consultations").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"demandeId":"credit-preprod","nom":"Cliente-A","prenoms":"Test",
						"dateNaissance":"1990-05-14","casDeTest":"INCIDENT"}"""))
				.andExpect(status().isNotFound());
		mvc.perform(get("/banque-de-france/consultations")).andExpect(status().isNotFound());
		assertThat(consultations.findAll()).isEmpty();
	}

}
