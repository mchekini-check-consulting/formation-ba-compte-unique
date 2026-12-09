package com.example.bouchonsidentite.fiscal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

// CU-295 critère 7 : la route du bouchon fiscal n'existe que si app.bouchon-fiscal.actif vaut true
// (BOUCHON_FISCAL_ACTIF dans helm.yaml : true en dev et qualif, false en preprod et prod).
class AdministrationFiscaleActivationTest {

	private final ApplicationContextRunner contexte = new ApplicationContextRunner()
			.withBean(AdministrationFiscaleService.class, () -> mock(AdministrationFiscaleService.class))
			.withUserConfiguration(AdministrationFiscaleController.class);

	@Test
	void actifEnDevEtQualif() {
		contexte.withPropertyValues("app.bouchon-fiscal.actif=true")
				.run(application -> assertThat(application).hasSingleBean(AdministrationFiscaleController.class));
	}

	@Test
	void absentEnPreprodEtProd() {
		contexte.withPropertyValues("app.bouchon-fiscal.actif=false")
				.run(application -> assertThat(application).doesNotHaveBean(AdministrationFiscaleController.class));
	}

	@Test
	void absentSansReglage() {
		contexte.run(application -> assertThat(application).doesNotHaveBean(AdministrationFiscaleController.class));
	}

}
