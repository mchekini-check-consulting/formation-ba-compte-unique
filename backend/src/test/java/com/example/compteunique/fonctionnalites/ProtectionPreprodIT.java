package com.example.compteunique.fonctionnalites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.ordres.PositionsContrat;

// Décision PO du 30/11/2026 : application démarrée comme en preprod, avec des variables de test activées par erreur.
@SpringBootTest(properties = { "KAFKA_GROUP_ID_PREFIXE=cu-epargne-preprod", "EXECUTION_SIMULEE=true",
		"REGISTRE_SIMULE=true", "ORDRES_SIMULES=true", "app.test.execution-simulee=true",
		"app.test.registre-simule=true", "app.test.ordres-simules=true", "app.test.date-metier-modifiable=true" })
@Testcontainers
class ProtectionPreprodIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ApplicationContext contexte;
	@Autowired
	private Environment environnement;
	@Autowired
	private PositionsContrat positions;
	@Autowired
	private DateMetier dateMetier;

	@Test
	@DisplayName("Aucune page de test n'existe, positions de test et date métier refusées, malgré les variables activées")
	void refusees() {
		assertThat(ProtectionFonctionsDeTest.INTERRUPTEURS)
				.allSatisfy(i -> assertThat(environnement.getProperty(i)).as(i).isEqualTo("false"));
		assertThat(Arrays.stream(contexte.getBeanDefinitionNames())).doesNotContain("executionTestController",
				"positionsTestController", "ordresTestController", "catalogueTestController", "gestionTestController",
				"journalRecetteController", "ppeTestController", "adequationTestController", "scenariosControleController",
				"livretATestController", "refusBanqueTestController", "virementTestController");
		BigDecimal dix = BigDecimal.TEN;
		assertThatThrownBy(() -> positions.enregistrerPositionTest("AV-1", "QZ0000000017", dix, null))
				.hasMessageContaining("ne sont pas disponibles");
		assertThatThrownBy(positions::viderPositionsDeTest).hasMessageContaining("ne sont pas disponibles");
		LocalDateTime date = LocalDateTime.of(2026, 12, 1, 10, 0);
		assertThatThrownBy(() -> dateMetier.changer(date, "Test")).hasMessageContaining("ne peut pas être modifiée");
	}

}
