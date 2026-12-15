package com.example.compteunique.credit;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

import jakarta.servlet.http.Cookie;

// CU-363 contre un vrai PostgreSQL : la migration V58 crée credit.situation_financiere et l'entité lui correspond
// (ddl-auto: validate). Une cliente de démonstration déclare ses revenus et charges, puis le simulateur (CU-355)
// calcule son taux d'endettement au lieu de l'afficher « à calculer ».
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.fonctionnalites.simulateur-credit=true" })
@AutoConfigureMockMvc
@Testcontainers
class SituationFinanciereIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ConnexionService connexion;

	@Test
	void declarerPuisSimuler() throws Exception {
		Cookie session = new Cookie(ConnexionController.COOKIE_SESSION,
				connexion.connecter("TEST-CLIENTE-B", "Demo-Connexion1!", null).jetonSession());

		mvc.perform(get("/situation-financiere").cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.revenusNets", nullValue())).andExpect(jsonPath("$.aJour", is(false)));
		mvc.perform(get("/simulateur-credit").cookie(session)).andExpect(jsonPath("$.budgetConnu", is(false)));

		mvc.perform(put("/situation-financiere").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"revenusNets\": 0, \"loyerOuCreditImmobilier\": 0, \"creditsEnCours\": 0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.champs.revenusNets", is("Indiquez vos revenus mensuels")));

		mvc.perform(put("/situation-financiere").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"revenusNets\": 2500, \"loyerOuCreditImmobilier\": 700, \"creditsEnCours\": 150}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.aJour", is(true)));
		mvc.perform(get("/situation-financiere").cookie(session)).andExpect(jsonPath("$.revenusNets", is(2500.0)))
				.andExpect(jsonPath("$.loyerOuCreditImmobilier", is(700.0)))
				.andExpect(jsonPath("$.creditsEnCours", is(150.0))).andExpect(jsonPath("$.aJour", is(true)));

		mvc.perform(get("/simulateur-credit").cookie(session)).andExpect(jsonPath("$.budgetConnu", is(true)));
		mvc.perform(post("/simulateur-credit/simulations").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"montant\": 10000, \"dureeMois\": 60}")).andExpect(status().isOk())
				.andExpect(jsonPath("$.mensualite", is(193.51))).andExpect(jsonPath("$.tauxEndettementPct", is(41.74)));
	}

	@Test
	void exigeUneSession() throws Exception {
		mvc.perform(get("/situation-financiere")).andExpect(status().isUnauthorized());
		mvc.perform(put("/situation-financiere").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
	}

}
