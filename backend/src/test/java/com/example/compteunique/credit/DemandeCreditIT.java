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
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-366 contre un vrai PostgreSQL : la migration V60 crée credit.demande_credit et l'entité lui correspond
// (ddl-auto: validate). Une cliente simule, lit la fiche, doit déclarer sa situation financière, puis fait sa demande
// (statut « Demandée ») ; la redemander renvoie la même ; une autre cliente ne voit pas cette simulation.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.fonctionnalites.simulateur-credit=true" })
@AutoConfigureMockMvc
@Testcontainers
class DemandeCreditIT {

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

	@Test
	void faireSaDemande() throws Exception {
		Cookie session = session("TEST-CLIENTE-A");
		String reponse = mvc.perform(post("/simulateur-credit/simulations").cookie(session)
				.contentType(MediaType.APPLICATION_JSON).content("{\"montant\": 10000, \"dureeMois\": 60}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		long simulation = ((Number) JsonPath.read(reponse, "$.id")).longValue();
		String demande = "/simulateur-credit/simulations/" + simulation + "/demande";

		mvc.perform(get(demande).cookie(session)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", is(DemandeCreditCliente.FICHE_NON_LUE)));
		mvc.perform(post("/simulateur-credit/simulations/" + simulation + "/fiche").cookie(session))
				.andExpect(status().isOk());
		mvc.perform(post("/simulateur-credit/simulations/" + simulation + "/fiche/lue").cookie(session))
				.andExpect(status().isOk());

		mvc.perform(post(demande).cookie(session)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", is(DemandeCreditCliente.SITUATION_A_DECLARER)))
				.andExpect(jsonPath("$.lien", is("situation-financiere")));
		mvc.perform(put("/situation-financiere").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"revenusNets\": 3200, \"loyerOuCreditImmobilier\": 700, \"creditsEnCours\": 0}"))
				.andExpect(status().isOk());

		mvc.perform(get(demande).cookie(session)).andExpect(status().isNoContent());
		mvc.perform(post(demande).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.statut", is("Demandée"))).andExpect(jsonPath("$.motif", nullValue()))
				.andExpect(jsonPath("$.montant", is(10000.0))).andExpect(jsonPath("$.dureeMois", is(60)));
		mvc.perform(get(demande).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.statut", is("Demandée")));
		mvc.perform(post(demande).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.simulationId", is((int) simulation)));

		mvc.perform(post(demande).cookie(session("TEST-CLIENTE-B"))).andExpect(status().isNotFound());
	}

	@Test
	void exigeUneSession() throws Exception {
		mvc.perform(get("/simulateur-credit/simulations/1/demande")).andExpect(status().isUnauthorized());
		mvc.perform(post("/simulateur-credit/simulations/1/demande")).andExpect(status().isUnauthorized());
	}

}
