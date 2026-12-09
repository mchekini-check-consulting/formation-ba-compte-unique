package com.example.compteunique.logging;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Ligne de chaque requête HTTP (couche controller). CU-543 : au niveau debug (visible en dev seulement) ; une
 * réponse 5xx ou une erreur non gérée est écrite en error avec le code réel (500 si l'erreur n'a pas encore
 * fixé le code), le modèle de la route (jamais ses valeurs), le type d'erreur (err) et l'identifiant de demande.
 */
@Component
public class RequestLoggingInterceptor implements HandlerInterceptor {

	private static final Logger log = LoggerFactory.getLogger(RequestLoggingInterceptor.class);
	private static final String ATTRIBUT_DEBUT = RequestLoggingInterceptor.class.getName() + ".debut";
	static final String ERREUR_INATTENDUE = "erreur inattendue";

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		request.setAttribute(ATTRIBUT_DEBUT, System.currentTimeMillis());
		return true;
	}

	@Override
	public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
			Exception exception) {
		// CU-543 : échecs des services en attente, jugés selon la réponse (refus métier 4xx → debug, panne → warn).
		LoggableAspect.ecrireEchecsEnAttente(request, statut(response, exception));
		// Méthode annotée @LogMetier : sa ligne, plus détaillée, est écrite par LogsControleur. Page d'erreur de
		// Spring (/error) : l'erreur a déjà été écrite par la requête d'origine.
		if (handler instanceof HandlerMethod methode && methode.hasMethodAnnotation(LogMetier.class)
				|| request.getDispatcherType() == DispatcherType.ERROR) {
			return;
		}
		Long debut = (Long) request.getAttribute(ATTRIBUT_DEBUT);
		long duree = debut == null ? 0 : System.currentTimeMillis() - debut;
		int statut = statut(response, exception);
		String route = route(request);
		ContexteMdc contexte = ContexteMdc.ouvrir()
				.avec("layer", "controller")
				.avec("method", request.getMethod())
				.avec("route", route)
				.avec("status", String.valueOf(statut))
				.avec("durationMs", String.valueOf(duree));
		if (exception != null) {
			contexte.avec("err", exception.getClass().getSimpleName());
		}
		try (contexte) {
			if (statut >= 500) {
				// 503 et autres pannes prévues (ex. vérification indisponible) : réponse voulue par le code.
				log.error("{}", exception != null || statut == 500 ? ERREUR_INATTENDUE : "service indisponible");
			} else {
				log.debug("{} {} -> {} ({} ms)", request.getMethod(), route, statut, duree);
			}
		}
	}

	/** Une erreur non gérée n'a pas encore fixé le code de la réponse (200 à ce stade) : c'est un 500. */
	static int statut(HttpServletResponse response, Exception exception) {
		return exception != null && response.getStatus() < 500 ? 500 : response.getStatus();
	}

	private String route(HttpServletRequest request) {
		Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		return pattern != null ? pattern.toString() : "unmatched";
	}

}
