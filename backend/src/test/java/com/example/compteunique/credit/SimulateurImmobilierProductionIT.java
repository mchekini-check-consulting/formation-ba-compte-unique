package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;

import jakarta.servlet.http.Cookie;

// CU-584 / CU-589, réglages de preprod et prod : adresses de test absentes (404), valeur de test présente en base
// ignorée, simulateur refusé (409) tant que son interrupteur est désactivé.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.taux-usure-modifiable=false", "app.fonctionnalites.simulateur-credit-immo=false" })
@AutoConfigureMockMvc
@Testcontainers
class SimulateurImmobilierProductionIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private Baremes baremes;

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private JdbcTemplate sql;

	@Test
	void valeursDeTestIgnoreesEtSimulateurRefuse() throws Exception {
		mvc.perform(get("/test/baremes-credit")).andExpect(status().isNotFound());
		mvc.perform(post("/test/baremes-credit").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isNotFound());
		mvc.perform(post("/test/baremes-credit/valeurs-officielles")).andExpect(status().isNotFound());
		mvc.perform(get("/simulateur-credit-immo")).andExpect(status().isConflict());
		mvc.perform(post("/simulateur-credit-immo/simulations").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isConflict());
		mvc.perform(post("/simulateur-credit-immo/frais-notaire").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isConflict());
		mvc.perform(get("/decouverte-credit-immo")).andExpect(status().isConflict());

		mvc.perform(get("/mon-simulateur-credit-immo")).andExpect(status().isUnauthorized());
		Cookie session = new Cookie(ConnexionController.COOKIE_SESSION,
				connexion.connecter("TEST-CLIENTE-B", "Demo-Connexion1!", null).jetonSession());
		mvc.perform(get("/mon-simulateur-credit-immo").cookie(session)).andExpect(status().isConflict());
		mvc.perform(post("/mon-simulateur-credit-immo/simulations").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{}")).andExpect(status().isConflict());
		// CU-600 : interrupteur « demande-credit-immo » non réglé : dossier inaccessible, lecture comprise.
		mvc.perform(get("/dossiers-credit-immo").cookie(session)).andExpect(status().isConflict());
		mvc.perform(post("/dossiers-credit-immo").cookie(session)).andExpect(status().isConflict());
		mvc.perform(get("/dossiers-credit-immo/1").cookie(session)).andExpect(status().isConflict());
		mvc.perform(delete("/dossiers-credit-immo/1").cookie(session)).andExpect(status().isConflict());

		sql.update("""
				insert into credit.bareme (type, valeur, date_debut, date_fin, source, de_test, ajoute_le)
				values ('GARANTIE_IMMO', 9.99, ?, ?, 'Valeur de test', true, now())""", LocalDate.of(2026, 10, 1),
				LocalDate.of(2099, 12, 31));
		assertThat(baremes.exiger(List.of(TypeBareme.GARANTIE_IMMO)).get(TypeBareme.GARANTIE_IMMO))
				.isEqualByComparingTo("1.33");
	}

}
