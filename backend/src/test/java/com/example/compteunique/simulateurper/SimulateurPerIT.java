package com.example.compteunique.simulateurper;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

// CU-555 à CU-557 contre un vrai PostgreSQL : la migration V66 crée les deux paramètres datés du PER et les entités leur
// correspondent (ddl-auto: validate) ; le simulateur répond sans session ; une version s'ajoute sans remplacer l'autre.
@SpringBootTest(properties = { "app.fonctionnalites.simulateur-per=true", "app.test.ordres-simules=true" })
@AutoConfigureMockMvc
@Testcontainers
class SimulateurPerIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Test
	void hypothesesEtSimulationSansSession() throws Exception {
		mvc.perform(get("/simulateur-per")).andExpect(status().isOk())
				.andExpect(jsonPath("$.provisoires", is(true)))
				.andExpect(jsonPath("$.profils", hasSize(3)))
				.andExpect(jsonPath("$.profils[1].rendementUcPct", is(4.0)))
				.andExpect(jsonPath("$.gestionLibre.rendementUcPct", is(4.0)))
				.andExpect(jsonPath("$.limites.ageDepartDefaut", is(64)))
				.andExpect(jsonPath("$.limites.fraisMaxPct", is(5.0)))
				.andExpect(jsonPath("$.limites.fraisVersementMaxPct", is(5.0)))
				.andExpect(jsonPath("$.fraisVersementPct", is(0)))
				.andExpect(jsonPath("$.fiscalite.tauxPrelevementsSociauxPct", is(18.6)))
				.andExpect(jsonPath("$.mentions", hasSize(4)));

		// PER-27 : 5 000 € versés, plafond 6 000 €, TMI 30 % → 1 500 € d'économie, effort réel 3 500 €.
		mvc.perform(post("/simulateur-per/simulations").contentType(MediaType.APPLICATION_JSON).content("""
				{"ageActuel": 40, "ageDepart": 64, "versementInitial": 5000, "plafondAnnee": 6000, "tmi": 30,
				 "partFondsEurosPct": 50, "rendementFondsEurosPct": 2.9, "rendementUcPct": 4, "fraisFondsEurosPct": 0.7,
				 "fraisUcPct": 0.7, "fraisVersementPct": 0, "sortie": "CAPITAL", "tmiRetraite": 11}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.avecVosValeurs.economiesImpot", is(1500)))
				.andExpect(jsonPath("$.avecVosValeurs.effortReel", is(3500)));
		// CU-708 : frais sur versement de 5,01 % refusés par un appel direct.
		mvc.perform(post("/simulateur-per/simulations").contentType(MediaType.APPLICATION_JSON)
				.content("{\"ageActuel\": 40, \"ageDepart\": 64, \"versementInitial\": 5000, \"fraisVersementPct\": 5.01}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.champs.fraisVersementPct", is("Les frais doivent être compris entre 0 et 5 %.")));
		mvc.perform(post("/simulateur-per/simulations").contentType(MediaType.APPLICATION_JSON)
				.content("{\"ageActuel\": 17, \"ageDepart\": 64, \"versementInitial\": 5000}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.champs.ageActuel").exists());
	}

	@Test
	void nouvelleVersionDateeSansEcraserLAncienne() throws Exception {
		mvc.perform(post("/test/simulateur-per/fiscalite").contentType(MediaType.APPLICATION_JSON).content("""
				{"debutValidite": "2030-01-01", "passParAnnee": "2026=48060;2030=52000", "reportParAnneePlafond": "2000=3;2026=5",
				 "tauxPlafondPct": 10, "passMax": 8, "ageLimiteDeduction": 70, "tauxForfaitairePct": 12.8,
				 "tauxPrelevementsSociauxPct": 18.6, "abattementRentePct": 10, "fractionRenteParAge": "0=70;50=50;60=40;70=30"}"""))
				.andExpect(status().isOk());
		mvc.perform(post("/test/simulateur-per/fiscalite").contentType(MediaType.APPLICATION_JSON)
				.content("{\"debutValidite\": \"2031-01-01\", \"passParAnnee\": \"pas une liste\"}"))
				.andExpect(status().isBadRequest());

		mvc.perform(get("/test/simulateur-per")).andExpect(status().isOk())
				.andExpect(jsonPath("$.fiscalite", hasSize(2)))
				.andExpect(jsonPath("$.fiscalite[0].passParAnnee", is("2026=48060;2030=52000")))
				.andExpect(jsonPath("$.simulateur[0].valideConformite", is(false)));
	}

}
