package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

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

// CU-355 contre un vrai PostgreSQL : la migration V57 crée credit.simulation et credit.reglage_taux_credit, les
// entités leur correspondent (ddl-auto: validate) ; taux de test fixés puis retirés, avec le journal de recette ;
// le simulateur exige une session (401).
@SpringBootTest(properties = { "app.test.taux-usure-modifiable=true", "app.fonctionnalites.outils-test=true",
		"app.fonctionnalites.simulateur-credit=true" })
@AutoConfigureMockMvc
@Testcontainers
class SimulateurCreditIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private SimulationCreditRepository simulations;

	@Test
	void uneSimulationEstConservee() {
		UUID cliente = UUID.randomUUID();
		var taux = new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30"));
		simulations.save(new SimulationCredit(cliente, new BigDecimal("10000.00"), 60, taux, new BigDecimal("193.51"),
				new BigDecimal("6.21"), new BigDecimal("1610.60"), null, OffsetDateTime.now()));
		simulations.save(new SimulationCredit(cliente, new BigDecimal("12000.00"), 48, taux, new BigDecimal("281.00"),
				new BigDecimal("6.25"), new BigDecimal("1488.00"), new BigDecimal("31.50"), OffsetDateTime.now()));

		assertThat(simulations.findFirstByCustomerIdOrderByIdDesc(cliente)).hasValueSatisfying(s -> {
			assertThat(s.getMontant()).isEqualByComparingTo("12000");
			assertThat(s.getDureeMois()).isEqualTo(48);
			assertThat(s.getTauxEndettementPct()).isEqualByComparingTo("31.50");
		});
	}

	@Test
	void tauxDeTestPuisTauxDuProduit() throws Exception {
		mvc.perform(get("/test/taux-credit")).andExpect(status().isOk())
				.andExpect(jsonPath("$.enVigueur.tauxNominalPct", is(5.5)))
				.andExpect(jsonPath("$.enVigueur.tauxAssurancePct", is(0.3)));
		mvc.perform(put("/test/taux-credit").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tauxNominalPct\": 7.25, \"tauxAssurancePct\": 0}")).andExpect(status().isOk())
				.andExpect(jsonPath("$.tauxDeTest", is(true)));
		mvc.perform(put("/test/taux-credit").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tauxNominalPct\": -1, \"tauxAssurancePct\": 0}")).andExpect(status().isBadRequest());
		mvc.perform(post("/test/taux-credit/taux-du-produit")).andExpect(status().isOk())
				.andExpect(jsonPath("$.tauxDeTest", is(false)));
		mvc.perform(get("/test/journal")).andExpect(jsonPath("$[0].avant", is("7,25 % / 0,00 %")))
				.andExpect(jsonPath("$[0].apres", is("5,50 % / 0,30 % (taux du produit)")));
	}

	@Test
	void leSimulateurExigeUneSession() throws Exception {
		mvc.perform(get("/simulateur-credit")).andExpect(status().isUnauthorized());
		mvc.perform(post("/simulateur-credit/simulations").contentType(MediaType.APPLICATION_JSON)
				.content("{\"montant\": 10000, \"dureeMois\": 60}")).andExpect(status().isUnauthorized());
	}

}
