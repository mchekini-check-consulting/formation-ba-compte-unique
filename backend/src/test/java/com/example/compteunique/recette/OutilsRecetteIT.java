package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.conformite.ServiceSanctions;

// Partie A : chaque service /test/... répond sans session. B2 et migration V42 contre un vrai PostgreSQL.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OutilsRecetteIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping routes;

	@MockitoBean
	private ServiceSanctions sanctions;

	// Outils de recette (PO, 13/12/2026) : /test/presence lit le bouchon d'identification, absent ici.
	@MockitoBean
	private BouchonSelfie bouchonSelfie;

	@Test
	@DisplayName("Chaque adresse /test/... (lecture et modification) répond sans session")
	void toutesSansSession() throws Exception {
		Set<String> lues = new TreeSet<>();
		for (var route : routes.getHandlerMethods().entrySet()) {
			for (String adresse : route.getKey().getPatternValues()) {
				if (!adresse.startsWith("/test/")) {
					continue;
				}
				Set<RequestMethod> methodes = route.getKey().getMethodsCondition().getMethods();
				String chemin = adresse.replaceAll("\\{[^}]+}", "1");
				if (methodes.contains(RequestMethod.GET)) {
					lues.add(adresse);
					int code = http.perform(get(chemin)).andReturn().getResponse().getStatus();
					assertThat(code).as("GET " + adresse).isNotIn(401, 403).isLessThan(500);
				}
				boolean corps = Arrays.stream(route.getValue().getMethodParameters())
						.anyMatch(p -> p.hasParameterAnnotation(RequestBody.class));
				if (corps) {
					// Corps illisible : refusé (400) par la page elle-même, jamais faute de session.
					String methode = methodes.iterator().next().name();
					int code = http.perform(request(HttpMethod.valueOf(methode), chemin).contentType("application/json")
							.content("{")).andReturn().getResponse().getStatus();
					assertThat(code).as(methode + " " + adresse).isEqualTo(400);
				}
			}
		}
		assertThat(lues).hasSizeGreaterThan(20);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/test/journal", "/test/ppe", "/test/gestion", "/test/gestion/frais",
			"/test/gestion/signalements", "/test/livret-a/identite", "/test/ordres", "/test/ordres/positions",
			"/test/execution", "/test/evenements", "/test/alertes", "/test/catalogue/journal", "/test/date-metier",
			"/test/verification-beneficiaire", "/test/journal-securite", "/test/virements-entrants" })
	@DisplayName("Aucune session : la page de test répond")
	void sansSession(String adresse) throws Exception {
		http.perform(get(adresse)).andExpect(status().is2xxSuccessful());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/test/livret-a", "/test/virements", "/test/controle-ppe", "/test/adequation" })
	@DisplayName("Aucune session : cliente désignée par son identifiant, 404 avec un message s'il est inconnu")
	void parIdentifiant(String adresse) throws Exception {
		http.perform(get(adresse).param("identifiant", "00000000")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Aucune cliente")));
	}

	@Test
	@DisplayName("/test/evenements : filtre par type et date métier contre un vrai PostgreSQL ; date illisible refusée (400)")
	void filtreDesEvenements() throws Exception {
		http.perform(get("/test/evenements").param("type", "ExecutionDuJourTerminee").param("date", "2026-11-30"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.aDistribuer").isEmpty())
				.andExpect(jsonPath("$.types").isArray());
		http.perform(get("/test/evenements").param("type", "Inconnu")).andExpect(status().isOk());
		http.perform(get("/test/evenements").param("date", "hier")).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("CU-467 : grille modifiée puis « Revenir aux valeurs par défaut », journal avant / après")
	void grilleEtValeursParDefaut() throws Exception {
		http.perform(put("/test/gestion/quotas/DYNAMIQUE")
				.contentType("application/json").content("{\"partMinNonCotePct\": 10}")).andExpect(status().isOk());
		http.perform(get("/test/gestion")).andExpect(jsonPath("$.quotas[2].partMinNonCotePct").value(10));
		http.perform(get("/test/journal")).andExpect(jsonPath("$[0].avant").value("non coté 8.00 %, fonds en euros 25.00 %"))
				.andExpect(jsonPath("$[0].apres").value("non coté 10 %, fonds en euros 25.00 %"));

		http.perform(post("/test/gestion/valeurs-par-defaut")).andExpect(status().isOk())
				.andExpect(jsonPath("$.quotas[2].partMinNonCotePct").value(8))
				.andExpect(jsonPath("$.grille[0].defautFaibleRisquePct").exists());
	}

}
