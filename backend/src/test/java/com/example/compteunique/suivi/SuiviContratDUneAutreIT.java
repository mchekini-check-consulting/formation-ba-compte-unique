package com.example.compteunique.suivi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.gestion.ModeDeGestion;

import jakarta.servlet.http.Cookie;

// CU-577 contre un vrai PostgreSQL, par la vraie adresse HTTP et de vraies sessions : la cliente qui ouvre l'adresse du
// contrat d'une autre ne reçoit aucune donnée, exactement comme pour un contrat inventé.
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/demo")
@AutoConfigureMockMvc
@Testcontainers
class SuiviContratDUneAutreIT {

	private static final String CONTRAT = "PER-TITULAIRE";

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private CompteService comptes;

	@Autowired
	private ModeDeGestion gestion;

	private MockHttpServletResponse suivi(String jeton, String contrat) throws Exception {
		return http.perform(get("/suivi/contrats/" + contrat).cookie(new Cookie(ConnexionController.COOKIE_SESSION, jeton)))
				.andReturn().getResponse();
	}

	@Test
	void leContratDUneAutreClienteEstRefuseCommeUnContratInvente() throws Exception {
		String titulaire = connexion.connecter("TEST-CLIENTE-A", "Demo-Connexion1!", null).jetonSession();
		String curieuse = connexion.connecter("TEST-CLIENTE-B", "Demo-Connexion1!", null).jetonSession();
		UUID cliente = comptes.compteCourant(titulaire).getCustomerId();
		gestion.initialiser(CONTRAT, cliente, Produit.PER, 2050, "PRUDENT");

		assertThat(suivi(titulaire, CONTRAT).getStatus()).isEqualTo(200);

		MockHttpServletResponse refus = suivi(curieuse, CONTRAT);
		assertThat(refus.getStatus()).isEqualTo(403);
		assertThat(refus.getContentAsString()).doesNotContain(CONTRAT)
				.isEqualTo(suivi(curieuse, "PER-INVENTE").getContentAsString());
	}

}
