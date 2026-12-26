package com.example.compteunique.simulateurav;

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

// CU-548 / CU-549 contre un vrai PostgreSQL : la migration V65 crée les deux paramètres datés et les entités leur
// correspondent (ddl-auto: validate) ; le simulateur répond sans session ; une version s'ajoute sans remplacer l'autre.
@SpringBootTest(properties = { "app.fonctionnalites.simulateur-av=true", "app.test.ordres-simules=true",
		"app.simulateur-av.limite-par-minute=3" })
@AutoConfigureMockMvc
@Testcontainers
class SimulateurAvIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String SCENARIO_2 = """
			{"versementInitial": 10000, "frequence": "AUCUNE", "dureeAns": 10, "partFondsEurosPct": 0,
			 "rendementFondsEurosPct": 2.9, "rendementUcPct": 4, "fraisFondsEurosPct": 0.65, "fraisUcPct": 0.65, "fraisVersementPct": 0}""";

	@Autowired
	private MockMvc mvc;

	@Test
	void simulationSansSessionPuisLimiteParAdresse() throws Exception {
		mvc.perform(get("/simulateur-av")).andExpect(status().isOk())
				.andExpect(jsonPath("$.rendementFondsEurosPct", is(2.90)))
				.andExpect(jsonPath("$.fraisFondsEurosProvisoires", is(true)))
				.andExpect(jsonPath("$.rendementsUcProvisoires", is(true)))
				.andExpect(jsonPath("$.profils", hasSize(3)))
				.andExpect(jsonPath("$.profils[1].partFondsEurosPct", is(50.0)))
				.andExpect(jsonPath("$.profils[1].fraisUcPct", is(0.85)))
				.andExpect(jsonPath("$.limites.dureeMaxAns", is(30)))
				.andExpect(jsonPath("$.limites.fraisMaxPct", is(5.0)))
				.andExpect(jsonPath("$.limites.fraisVersementMaxPct", is(5.0)))
				.andExpect(jsonPath("$.limites.rendementMaxPct", is(8.0)))
				.andExpect(jsonPath("$.fiscalite.abattementSeul", is(4600.0)))
				.andExpect(jsonPath("$.mentions[0]", is("Estimation non contractuelle.")));

		mvc.perform(post("/simulateur-av/simulations").contentType(MediaType.APPLICATION_JSON).content(SCENARIO_2)
				.with(r -> { r.setRemoteAddr("10.1.2.3"); return r; }))
				.andExpect(status().isOk()).andExpect(jsonPath("$.avecVosValeurs.capital", is(13868)))
				.andExpect(jsonPath("$.avecVosValeurs.fraisEstimes", is(934)))
				.andExpect(jsonPath("$.avecNosFrais.capital", is(13868))).andExpect(jsonPath("$.ecart", is(0)));

		// CU-708 : 5 % acceptés, 5,01 % refusés par un appel direct ; nos frais lus par le serveur dans la même réponse.
		mvc.perform(post("/simulateur-av/simulations").contentType(MediaType.APPLICATION_JSON)
				.content(SCENARIO_2.replace("\"fraisVersementPct\": 0", "\"fraisVersementPct\": 5"))
				.with(r -> { r.setRemoteAddr("10.1.2.4"); return r; })).andExpect(status().isOk())
				.andExpect(jsonPath("$.avecVosValeurs.montantInvesti", is(9500)))
				.andExpect(jsonPath("$.avecNosFrais.capital", is(13868)));
		mvc.perform(post("/simulateur-av/simulations").contentType(MediaType.APPLICATION_JSON)
				.content(SCENARIO_2.replace("\"fraisVersementPct\": 0", "\"fraisVersementPct\": 5.01"))
				.with(r -> { r.setRemoteAddr("10.1.2.4"); return r; })).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.champs.fraisVersementPct", is("Les frais doivent être compris entre 0 et 5 %.")));

		mvc.perform(post("/simulateur-av/simulations").contentType(MediaType.APPLICATION_JSON)
				.content("{\"versementInitial\": 50, \"dureeAns\": 35}")
				.with(r -> { r.setRemoteAddr("10.1.2.3"); return r; }))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.champs.dureeAns", is("La durée doit être comprise entre 1 et 30 ans.")));
		mvc.perform(post("/simulateur-av/simulations").contentType(MediaType.APPLICATION_JSON).content(SCENARIO_2)
				.with(r -> { r.setRemoteAddr("10.1.2.3"); return r; })).andExpect(status().isOk());
		mvc.perform(post("/simulateur-av/simulations").contentType(MediaType.APPLICATION_JSON).content(SCENARIO_2)
				.with(r -> { r.setRemoteAddr("10.1.2.3"); return r; })).andExpect(status().isTooManyRequests());
	}

	@Test
	void nouvelleVersionDateeSansEcraserLAncienne() throws Exception {
		mvc.perform(post("/test/simulateur-av/fiscalite").contentType(MediaType.APPLICATION_JSON).content("""
				{"debutValidite": "2030-01-01", "tauxForfaitairePct": 12.8, "tauxReduitPct": 7.5, "abattementSeul": 4600,
				 "abattementCouple": 9200, "seuilVersements": 150000, "tauxPrelevementsSociauxPct": 18.6,
				 "ancienneteAns": 8}""")).andExpect(status().isOk());
		mvc.perform(post("/test/simulateur-av/fiscalite").contentType(MediaType.APPLICATION_JSON)
				.content("{\"debutValidite\": \"2018-01-01\"}")).andExpect(status().isBadRequest());

		mvc.perform(get("/test/simulateur-av")).andExpect(status().isOk())
				.andExpect(jsonPath("$.fiscalite", hasSize(2)))
				.andExpect(jsonPath("$.fiscalite[0].tauxPrelevementsSociauxPct", is(18.6)))
				.andExpect(jsonPath("$.fiscalite[1].tauxPrelevementsSociauxPct", is(17.2)))
				.andExpect(jsonPath("$.simulateur[0].rendementUcPrudentPct", is(3.0)))
				.andExpect(jsonPath("$.simulateur[0].valideConformite", is(false)));
		// La version de 2030 n'est pas encore en vigueur.
		mvc.perform(get("/simulateur-av")).andExpect(jsonPath("$.fiscalite.tauxPrelevementsSociauxPct", is(17.2)));
	}

}
