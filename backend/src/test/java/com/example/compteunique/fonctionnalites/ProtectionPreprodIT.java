package com.example.compteunique.fonctionnalites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.ordres.PositionsContrat;

// Décision PO du 30/11/2026 : application démarrée comme en preprod, avec des variables de test activées par erreur.
@SpringBootTest(properties = { "KAFKA_GROUP_ID_PREFIXE=cu-epargne-preprod", "EXECUTION_SIMULEE=true",
		"REGISTRE_SIMULE=true", "ORDRES_SIMULES=true", "app.test.execution-simulee=true",
		"app.test.registre-simule=true", "app.test.ordres-simules=true", "app.test.date-metier-modifiable=true",
		"app.fonctionnalites.outils-test=true", "app.messages.capture=true", "app.test.journal-consultable=true",
		"app.test.evenements-simules=true", "app.test.catalogue-simule=true", "app.test.virements-simules=true",
		"app.test.livret-a-simule=true", "app.test.taux-usure-modifiable=true",
		"app.fonctionnalites.gros-virements=true" })
@AutoConfigureMockMvc
@Testcontainers
class ProtectionPreprodIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;
	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping routes;
	@Autowired
	private ApplicationContext contexte;
	@Autowired
	private Environment environnement;
	@Autowired
	private PositionsContrat positions;
	@Autowired
	private DateMetier dateMetier;

	@Test
	@DisplayName("Aucune adresse /test/... ne reste, sauf la date métier, les messages et le journal de sécurité, refusés")
	void adressesRestantes() throws Exception {
		Set<String> restantes = new TreeSet<>();
		routes.getHandlerMethods().keySet().stream().flatMap(r -> r.getPatternValues().stream())
				.filter(a -> a.startsWith("/test/")).forEach(restantes::add);
		assertThat(restantes).containsExactly("/test/date-metier", "/test/date-metier/date-reelle",
				"/test/date-metier/journal", "/test/emails", "/test/journal-securite", "/test/sms");
		for (String vide : new String[] { "/test/emails", "/test/journal-securite", "/test/sms" }) {
			assertThat(http.perform(get(vide)).andReturn().getResponse().getStatus()).as(vide).isEqualTo(404);
		}
		assertThat(http.perform(get("/test/date-metier/journal")).andReturn().getResponse().getStatus())
				.isEqualTo(403);
		assertThat(http.perform(post("/test/date-metier/date-reelle").contentType("application/json")
				.content("{\"auteur\":\"Test\"}")).andReturn().getResponse().getStatus()).isEqualTo(403);
		assertThat(http.perform(get("/test/date-metier")).andReturn().getResponse().getContentAsString())
				.contains("\"modifiable\":false");
		assertThat(http.perform(get("/fonctionnalites")).andReturn().getResponse().getContentAsString())
				.contains("\"outils-test\":false").contains("\"gros-virements\":false");
	}

	@Test
	@DisplayName("Aucune page de test n'existe, positions de test et date métier refusées, malgré les variables activées")
	void refusees() {
		assertThat(ProtectionFonctionsDeTest.INTERRUPTEURS)
				.allSatisfy(i -> assertThat(environnement.getProperty(i)).as(i).isEqualTo("false"));
		assertThat(Arrays.stream(contexte.getBeanDefinitionNames())).doesNotContain("executionTestController",
				"positionsTestController", "ordresTestController", "catalogueTestController", "gestionTestController",
				"journalRecetteController", "clientesDeTestController", "ppeTestController", "adequationTestController", "scenariosControleController",
				"livretATestController", "refusBanqueTestController", "virementTestController", "tauxUsureController", "tauxCreditController",
				"outilsAssuranceController", "outilsAssurance", "assureurSimule", "outilsVirementsController", "virementsFictifs");
		BigDecimal dix = BigDecimal.TEN;
		assertThatThrownBy(() -> positions.enregistrerPositionTest("AV-1", "QZ0000000017", dix, null))
				.hasMessageContaining("ne sont pas disponibles");
		assertThatThrownBy(positions::viderPositionsDeTest).hasMessageContaining("ne sont pas disponibles");
		LocalDateTime date = LocalDateTime.of(2026, 12, 1, 10, 0);
		assertThatThrownBy(() -> dateMetier.changer(date, "Test")).hasMessageContaining("ne peut pas être modifiée");
	}

}
