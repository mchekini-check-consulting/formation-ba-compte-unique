package com.example.compteunique.credit;

import static org.hamcrest.Matchers.is;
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

import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-357 contre un vrai PostgreSQL : la migration V59 crée credit.consultation_fiche et l'entité lui correspond
// (ddl-auto: validate). Une cliente simule, ne peut pas cocher la case avant d'ouvrir la fiche, l'ouvre puis la coche ;
// une nouvelle simulation repart d'une fiche non lue ; la fiche d'une autre cliente est introuvable.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.fonctionnalites.simulateur-credit=true" })
@AutoConfigureMockMvc
@Testcontainers
class FicheInformationIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ConnexionService connexion;

	private Cookie session(String identifiant) {
		return new Cookie(ConnexionController.COOKIE_SESSION,
				connexion.connecter(identifiant, "Demo-Connexion1!", null).jetonSession());
	}

	private long simuler(Cookie session) throws Exception {
		String reponse = mvc.perform(post("/simulateur-credit/simulations").cookie(session)
				.contentType(MediaType.APPLICATION_JSON).content("{\"montant\": 10000, \"dureeMois\": 60}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(reponse, "$.id")).longValue();
	}

	@Test
	void ouvrirPuisCocher() throws Exception {
		Cookie session = session("TEST-CLIENTE-A");
		long simulation = simuler(session);
		String fiche = "/simulateur-credit/simulations/" + simulation + "/fiche";

		mvc.perform(post(fiche + "/lue").cookie(session)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", is("Ouvrez la fiche d'information avant de cocher la case.")));
		mvc.perform(post(fiche).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.version", is("2026-12-provisoire")))
				.andExpect(jsonPath("$.mensualite", is(193.51))).andExpect(jsonPath("$.montantTotalDu", is(11610.6)))
				.andExpect(jsonPath("$.lue", is(false)));
		mvc.perform(post(fiche + "/lue").cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.lue", is(true)));

		long nouvelle = simuler(session);
		mvc.perform(post("/simulateur-credit/simulations/" + nouvelle + "/fiche/lue").cookie(session))
				.andExpect(status().isConflict());

		// L'autre cliente a son propre compte courant (elle peut simuler), mais pas accès à la fiche de la première.
		Cookie autre = session("TEST-CLIENTE-B");
		simuler(autre);
		mvc.perform(post(fiche).cookie(autre)).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message", is("Simulation introuvable")));
		mvc.perform(post("/simulateur-credit/simulations/999999/fiche").cookie(session))
				.andExpect(status().isNotFound());
	}

	@Test
	void exigeUneSession() throws Exception {
		mvc.perform(post("/simulateur-credit/simulations/1/fiche")).andExpect(status().isUnauthorized());
		mvc.perform(post("/simulateur-credit/simulations/1/fiche/lue")).andExpect(status().isUnauthorized());
	}

}
