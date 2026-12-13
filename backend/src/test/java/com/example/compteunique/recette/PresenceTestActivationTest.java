package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

// Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence » n'existe qu'avec l'interrupteur « Outils
// de test » (FONCTIONNALITE_OUTILS_TEST, helm.yaml : true en dev et qualif, false en preprod et prod).
class PresenceTestActivationTest {

	private final ApplicationContextRunner contexte = new ApplicationContextRunner()
			.withBean(PresenceTest.class, () -> mock(PresenceTest.class))
			.withUserConfiguration(PresenceTestController.class);

	@Test
	@DisplayName("Local, dev et qualif : la route existe")
	void actifEnTest() {
		contexte.withPropertyValues("app.fonctionnalites.outils-test=true")
				.run(c -> assertThat(c).hasSingleBean(PresenceTestController.class));
	}

	@Test
	@DisplayName("Preprod et prod : la route n'existe pas (404)")
	void absentEnPreprodEtProd() {
		contexte.withPropertyValues("app.fonctionnalites.outils-test=false")
				.run(c -> assertThat(c).doesNotHaveBean(PresenceTestController.class));
		contexte.run(c -> assertThat(c).doesNotHaveBean(PresenceTestController.class));
	}

}
