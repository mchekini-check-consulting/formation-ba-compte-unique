package com.example.bouchonsidentite.fiscal;

import static org.assertj.core.api.Assertions.assertThat;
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

// CU-295 critère 7 : application démarrée avec le réglage de preprod et de prod (BOUCHON_FISCAL_ACTIF=false) :
// toute interrogation est refusée (adresse introuvable, 404) et rien n'est enregistré dans le journal du bouchon.
// make test-integration ; Docker requis.
@SpringBootTest(properties = "app.bouchon-fiscal.actif=false")
@AutoConfigureMockMvc
@Testcontainers
class BouchonFiscalDesactiveIT {

	private static final String INTERROGATION = """
			{"demandeId":"demande-preprod","nom":"Cliente-A","prenoms":"Test","sexe":"F",
			"dateNaissance":"1990-05-14","lieuNaissance":"Paris","partageDetailAutorise":true,
			"casDeTest":"SANS_LIVRET_A"}""";

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private InterrogationFiscaleRepository interrogations;

	@Test
	void aucuneInterrogationPossible() throws Exception {
		mvc.perform(post("/administration-fiscale/interrogations").contentType(MediaType.APPLICATION_JSON)
				.content(INTERROGATION)).andExpect(status().isNotFound());
		assertThat(interrogations.findAll()).noneMatch(trace -> "demande-preprod".equals(trace.getDemandeId()));
	}

}
