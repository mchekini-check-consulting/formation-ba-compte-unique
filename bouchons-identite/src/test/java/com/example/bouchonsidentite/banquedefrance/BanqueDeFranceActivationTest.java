package com.example.bouchonsidentite.banquedefrance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

// CU-373 : la route du bouchon de la Banque de France n'existe que si app.bouchon-banque-de-france.actif vaut
// true (BOUCHON_BANQUE_DE_FRANCE_ACTIF dans helm.yaml : true en dev et qualif, false en preprod et prod).
class BanqueDeFranceActivationTest {

	private final ApplicationContextRunner contexte = new ApplicationContextRunner()
			.withBean(BanqueDeFranceService.class, () -> mock(BanqueDeFranceService.class))
			.withUserConfiguration(BanqueDeFranceController.class);

	@Test
	void actifEnDevEtQualif() {
		contexte.withPropertyValues("app.bouchon-banque-de-france.actif=true")
				.run(application -> assertThat(application).hasSingleBean(BanqueDeFranceController.class));
	}

	@Test
	void absentEnPreprodEtProd() {
		contexte.withPropertyValues("app.bouchon-banque-de-france.actif=false")
				.run(application -> assertThat(application).doesNotHaveBean(BanqueDeFranceController.class));
	}

	@Test
	void absentSansReglage() {
		contexte.run(application -> assertThat(application).doesNotHaveBean(BanqueDeFranceController.class));
	}

}
