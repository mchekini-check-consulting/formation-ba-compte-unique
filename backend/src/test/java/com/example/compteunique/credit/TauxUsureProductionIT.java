package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;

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

// CU-374 critère 5 : réglages de preprod et prod (TAUX_USURE_MODIFIABLE=false) : taux officiel, adresses
// de test absentes (404), changement refusé par le service.
@SpringBootTest(properties = "app.test.taux-usure-modifiable=false")
@AutoConfigureMockMvc
@Testcontainers
class TauxUsureProductionIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private TauxUsure tauxUsure;

	@Test
	void leTauxOfficielNePeutPasEtreChange() throws Exception {
		mvc.perform(put("/test/taux-usure").contentType(MediaType.APPLICATION_JSON).content("{\"tauxPct\": 21.5}"))
				.andExpect(status().isNotFound());
		mvc.perform(post("/test/taux-usure/taux-officiel")).andExpect(status().isNotFound());
		mvc.perform(get("/test/taux-usure")).andExpect(status().isNotFound());
		mvc.perform(get("/test/taux-credit")).andExpect(status().isNotFound());

		assertThatThrownBy(() -> tauxUsure.fixer(new BigDecimal("21.5")))
				.hasMessageContaining("ne peut pas être modifié");
		assertThat(tauxUsure.enVigueur()).isEqualByComparingTo("8.00");
	}

}
