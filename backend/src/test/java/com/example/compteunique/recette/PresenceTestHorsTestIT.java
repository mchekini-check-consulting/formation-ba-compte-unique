package com.example.compteunique.recette;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

// Outils de recette (PO, 13/12/2026) : en preprod et prod (FONCTIONNALITE_OUTILS_TEST=false, BOUCHONS_IDENTITE_URL
// vide), « Passer la vérification de présence » n'existe pas : le serveur refuse l'appel (404).
@SpringBootTest(properties = { "app.fonctionnalites.outils-test=false", "app.recette.bouchons-identite-url=" })
@AutoConfigureMockMvc
@Testcontainers
class PresenceTestHorsTestIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;

	@MockitoBean
	private ServiceSanctions sanctions;

	@Test
	@DisplayName("Preprod et prod : liste et « Passer » refusés (404)")
	void refuseHorsTest() throws Exception {
		http.perform(get("/test/presence")).andExpect(status().isNotFound());
		http.perform(post("/test/presence/ref-1/passer")).andExpect(status().isNotFound());
	}

}
