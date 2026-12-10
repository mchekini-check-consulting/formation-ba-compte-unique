package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * CU-543 (PO 09/12/2026) : la ligne « … : echec » d'un service passe en debug quand l'échec est un refus métier déjà
 * porté par la ligne de l'action (réponse 4xx : connexion refusée, montant sous le minimum, code SMS faux...) ; un
 * échec technique (exception imprévue, service indisponible, erreur de base) reste en warn avec son type d'erreur.
 */
class EchecsDesServicesTest {

	/** Refus métier de l'application (comme DemandeRefusee, ConnexionRefuseeException...). */
	static class RefusDeTest extends RuntimeException {

		private static final long serialVersionUID = 1L;

		RefusDeTest() {
			super("refus");
		}

	}

	/** Panne simulée par un outil de recette (comme PanneSimulee). */
	static class PanneSimuleeDeTest extends RuntimeException implements NatureEchec {

		private static final long serialVersionUID = 1L;

		PanneSimuleeDeTest() {
			super("panne simulée");
		}

		@Override
		public boolean technique() {
			return true;
		}

		@Override
		public boolean simulee() {
			return true;
		}

	}

	/** Panne de l'application (comme PanneSimulee, JournalIndisponibleException...). */
	static class PanneDeTest extends RuntimeException {

		private static final long serialVersionUID = 1L;

		PanneDeTest() {
			super("panne");
		}

	}

	@Loggable
	public static class ServiceDeTest {

		public String operation(String cas) {
			switch (cas) {
				case "refus" -> throw new RefusDeTest();
				case "panne" -> throw new PanneDeTest();
				case "base" -> throw new DataAccessResourceFailureException("base");
				case "simulee" -> throw new PanneSimuleeDeTest();
				default -> {
					return "ok";
				}
			}
		}

	}

	@RestController
	static class ControleurDeTest {

		private final ServiceDeTest service;

		ControleurDeTest(ServiceDeTest service) {
			this.service = service;
		}

		@GetMapping("/operation/{cas}")
		public String operation(@PathVariable String cas) {
			return service.operation(cas);
		}

		@ExceptionHandler(RefusDeTest.class)
		public ResponseEntity<String> refus() {
			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("refusé");
		}

		@ExceptionHandler(DataAccessResourceFailureException.class)
		public ResponseEntity<String> base() {
			return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("indisponible");
		}

	}

	private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ControleurDeTest(proxy()))
			.addInterceptors(new RequestLoggingInterceptor())
			.build();

	private static ServiceDeTest proxy() {
		AspectJProxyFactory factory = new AspectJProxyFactory(new ServiceDeTest());
		factory.addAspect(new LoggableAspect());
		return factory.getProxy();
	}

	@Test
	@DisplayName("Refus métier (réponse 4xx) : la ligne « … : echec » est en debug, jamais visible en qualif ni en prod")
	void refusMetierEnDebug() throws Exception {
		try (CaptureLogs logs = CaptureLogs.de(LoggableAspect.class)) {
			mockMvc.perform(get("/operation/refus")).andExpect(status().isBadRequest());

			assertThat(logs.lignesInfo()).isEmpty();
			assertThat(logs.lignes()).filteredOn(ligne -> ligne.message().contains("echec")).singleElement()
					.satisfies(ligne -> {
						assertThat(ligne.niveau()).isEqualTo("DEBUG");
						assertThat(ligne.mdc()).containsEntry("err", "RefusDeTest");
					});
		}
	}

	@Test
	@DisplayName("Échec technique (erreur de base, service indisponible) : la ligne « … : echec » reste en warn avec err")
	void echecTechniqueEnWarn() throws Exception {
		try (CaptureLogs logs = CaptureLogs.de(LoggableAspect.class)) {
			mockMvc.perform(get("/operation/base")).andExpect(status().isServiceUnavailable());

			assertThat(logs.lignesInfo()).singleElement().satisfies(ligne -> {
				assertThat(ligne.niveau()).isEqualTo("WARN");
				assertThat(ligne.message()).contains("operation", "echec");
				assertThat(ligne.mdc()).containsEntry("layer", "service")
						.containsEntry("err", "DataAccessResourceFailureException");
			});
		}
	}

	@Test
	@DisplayName("Exception imprévue de l'application (réponse 500) : la ligne « … : echec » reste en warn avec err")
	void exceptionImprevueEnWarn() {
		try (CaptureLogs logs = CaptureLogs.de(LoggableAspect.class)) {
			assertThatThrownBy(() -> mockMvc.perform(get("/operation/panne")))
					.hasRootCauseInstanceOf(PanneDeTest.class);

			assertThat(logs.lignesInfo()).singleElement().satisfies(ligne -> {
				assertThat(ligne.niveau()).isEqualTo("WARN");
				assertThat(ligne.mdc()).containsEntry("layer", "service").containsEntry("err", "PanneDeTest");
			});
		}
	}

	@Test
	@DisplayName("Hors requête HTTP (événement Kafka, tâche planifiée) : un échec reste en warn")
	void horsRequeteEnWarn() {
		// Aucune requête en cours sur ce fil (un test précédent peut en avoir laissé une).
		RequestContextHolder.resetRequestAttributes();
		ServiceDeTest service = proxy();

		try (CaptureLogs logs = CaptureLogs.de(LoggableAspect.class)) {
			assertThatThrownBy(() -> service.operation("refus")).isInstanceOf(RefusDeTest.class);

			assertThat(logs.lignesInfo()).singleElement()
					.satisfies(ligne -> assertThat(ligne.niveau()).isEqualTo("WARN"));
		}
	}


	@Test
	@DisplayName("Outil de panne (PO 10/12/2026) : sa propre ligne « … : echec » reste en debug, même si la réponse est un 500")
	void panneSimuleeEnDebug() {
		try (CaptureLogs logs = CaptureLogs.de(LoggableAspect.class)) {
			assertThatThrownBy(() -> mockMvc.perform(get("/operation/simulee")))
					.hasRootCauseInstanceOf(PanneSimuleeDeTest.class);

			assertThat(logs.lignesInfo()).isEmpty();
			assertThat(logs.lignes()).filteredOn(ligne -> ligne.message().contains("echec")).singleElement()
					.satisfies(ligne -> assertThat(ligne.niveau()).isEqualTo("DEBUG"));
		}
	}

}
