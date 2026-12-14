package com.example.compteunique.credit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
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

// CU-374 contre un vrai PostgreSQL : la migration V56 crée credit.reglage_taux_usure, l'entité lui correspond
// (ddl-auto: validate), un taux de test est conservé puis retiré, et chaque changement arrive au journal de recette.
@SpringBootTest(properties = { "app.test.taux-usure-modifiable=true", "app.fonctionnalites.outils-test=true" })
@AutoConfigureMockMvc
@Testcontainers
class TauxUsureIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Test
	void fixerPuisRevenirAuTauxOfficiel() throws Exception {
		mvc.perform(get("/test/taux-usure")).andExpect(status().isOk())
				.andExpect(jsonPath("$.tauxPct", is(8.0))).andExpect(jsonPath("$.tauxDeTest", is(false)))
				.andExpect(jsonPath("$.modifiable", is(true)));

		mvc.perform(put("/test/taux-usure").contentType(MediaType.APPLICATION_JSON).content("{\"tauxPct\": 21.5}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.tauxPct", is(21.5)))
				.andExpect(jsonPath("$.tauxDeTest", is(true)));
		mvc.perform(get("/test/taux-usure")).andExpect(jsonPath("$.tauxPct", is(21.5)));

		mvc.perform(put("/test/taux-usure").contentType(MediaType.APPLICATION_JSON).content("{\"tauxPct\": 0}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("0,01")));

		mvc.perform(post("/test/taux-usure/taux-officiel")).andExpect(status().isOk())
				.andExpect(jsonPath("$.tauxPct", is(8.0))).andExpect(jsonPath("$.tauxDeTest", is(false)));

		mvc.perform(get("/test/journal")).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].objet", is("Taux d'usure")))
				.andExpect(jsonPath("$[0].avant", is("21,50 %")))
				.andExpect(jsonPath("$[0].apres", is("8,00 % (officiel)")))
				.andExpect(jsonPath("$[1].apres", is("21,50 %")));
	}

}
