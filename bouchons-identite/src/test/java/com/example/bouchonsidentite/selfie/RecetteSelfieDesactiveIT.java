package com.example.bouchonsidentite.selfie;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Outils de recette (PO, 13/12/2026) : réglage de preprod et de prod (BOUCHON_RECETTE_ACTIF=false) : les routes de
// lecture des selfies n'existent pas (404). make test-integration ; Docker requis.
@SpringBootTest(properties = "app.bouchon-recette.actif=false")
@AutoConfigureMockMvc
@Testcontainers
class RecetteSelfieDesactiveIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Test
	void routesAbsentes() throws Exception {
		mvc.perform(get("/stripe-identity/recette/presences-en-attente")).andExpect(status().isNotFound());
		mvc.perform(get("/stripe-identity/verifications-selfie/ref-1/dernier")).andExpect(status().isNotFound());
	}

}
