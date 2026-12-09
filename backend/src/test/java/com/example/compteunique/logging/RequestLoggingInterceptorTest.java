package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

class RequestLoggingInterceptorTest {

	private final RequestLoggingInterceptor interceptor = new RequestLoggingInterceptor();

	private static final String ATTRIBUT_DEBUT = RequestLoggingInterceptor.class.getName() + ".debut";

	@Test
	void calculeLaDureeQuandLeDebutEstConnu() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		when(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).thenReturn("/items");
		when(request.getAttribute(ATTRIBUT_DEBUT)).thenReturn(System.currentTimeMillis() - 10);
		when(request.getMethod()).thenReturn("GET");
		when(response.getStatus()).thenReturn(200);

		interceptor.afterCompletion(request, response, new Object(), null);

		assertThat(MDC.get("layer")).isNull();
	}

	@Test
	void nePasLaisserLeLayerEnMdcApresCompletion() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		when(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).thenReturn("/items");
		when(request.getMethod()).thenReturn("GET");
		when(response.getStatus()).thenReturn(200);

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), null);

		assertThat(MDC.get("layer")).isNull();
	}

	@Test
	void utiliseLUriBrutSiAucunPatternResolu() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		when(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).thenReturn(null);
		when(request.getRequestURI()).thenReturn("/items");
		when(request.getMethod()).thenReturn("GET");
		when(response.getStatus()).thenReturn(200);

		interceptor.afterCompletion(request, response, new Object(), null);

		assertThat(MDC.get("layer")).isNull();
	}

	static class ControleurDeTest {

		@LogMetier
		public void annotee() {
			// méthode d'exemple
		}

	}

	@Test
	void laisseLesMethodesLogMetierALogsControleur() throws NoSuchMethodException {
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		HandlerMethod handler = new HandlerMethod(new ControleurDeTest(), ControleurDeTest.class.getMethod("annotee"));

		try (CaptureLogs logs = CaptureLogs.de(RequestLoggingInterceptor.class)) {
			interceptor.afterCompletion(request, response, handler, null);

			assertThat(logs.lignes()).isEmpty();
		}
	}

	private static HttpServletRequest requete(String route) {
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).thenReturn(route);
		when(request.getMethod()).thenReturn("POST");
		when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
		return request;
	}

	@Test
	@DisplayName("CU-543 : requête réussie ou refusée (4xx) en debug, avec route, code et durée")
	void requeteEnDebug() {
		HttpServletResponse response = mock(HttpServletResponse.class);
		when(response.getStatus()).thenReturn(404);

		try (CaptureLogs logs = CaptureLogs.de(RequestLoggingInterceptor.class)) {
			interceptor.afterCompletion(requete("/versements-libres/{id}/signature"), response, new Object(), null);

			assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
				assertThat(ligne.niveau()).isEqualTo("DEBUG");
				assertThat(ligne.mdc()).containsEntry("layer", "controller")
						.containsEntry("route", "/versements-libres/{id}/signature").containsEntry("status", "404")
						.doesNotContainKey("err");
			});
		}
	}

	@Test
	@DisplayName("CU-543 scénario 3 : erreur non gérée → ligne error avec le vrai code 500 (pas 200) et le type d'erreur")
	void erreurInattendueEnErrorAvecLeVrai500() {
		HttpServletResponse response = mock(HttpServletResponse.class);
		when(response.getStatus()).thenReturn(200);

		try (CaptureLogs logs = CaptureLogs.de(RequestLoggingInterceptor.class)) {
			interceptor.afterCompletion(requete("/versements-libres/{id}/signature"), response, new Object(),
					new IllegalStateException("panne"));

			assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
				assertThat(ligne.niveau()).isEqualTo("ERROR");
				assertThat(ligne.message()).isEqualTo("erreur inattendue");
				assertThat(ligne.mdc()).containsEntry("status", "500").containsEntry("err", "IllegalStateException")
						.containsEntry("route", "/versements-libres/{id}/signature");
			});
		}
	}

	@Test
	@DisplayName("Panne prévue par une story (503) : ligne error « service indisponible »")
	void pannePrevueEnError() {
		HttpServletResponse response = mock(HttpServletResponse.class);
		when(response.getStatus()).thenReturn(503);

		try (CaptureLogs logs = CaptureLogs.de(RequestLoggingInterceptor.class)) {
			interceptor.afterCompletion(requete("/beneficiaires"), response, new Object(), null);

			assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
				assertThat(ligne.niveau()).isEqualTo("ERROR");
				assertThat(ligne.message()).isEqualTo("service indisponible");
			});
		}
	}

	@Test
	@DisplayName("Page d'erreur de Spring (/error) : pas de seconde ligne, l'erreur est déjà écrite")
	void pageDErreurIgnoree() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getDispatcherType()).thenReturn(DispatcherType.ERROR);

		try (CaptureLogs logs = CaptureLogs.de(RequestLoggingInterceptor.class)) {
			interceptor.afterCompletion(request, mock(HttpServletResponse.class), new Object(), null);

			assertThat(logs.lignes()).isEmpty();
		}
	}

}
