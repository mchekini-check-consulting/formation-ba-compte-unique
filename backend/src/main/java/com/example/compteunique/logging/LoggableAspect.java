package com.example.compteunique.logging;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Détail technique des services {@link Loggable} (CU-543, règles 3 et 4) : « début » et « fin » au niveau debug
 * (visibles en dev seulement), un échec avec le type d'erreur (champ err) : warn, visible même en prod, sauf un refus
 * métier (réponse 4xx) déjà porté par la ligne de l'action, écrit en debug (PO 09/12/2026).
 */
@Aspect
@Component
public class LoggableAspect {

	private static final Logger log = LoggerFactory.getLogger(LoggableAspect.class);
	private static final String PAQUET_APPLICATION = "com.example.compteunique.";
	private static final String ATTRIBUT_ECHECS = LoggableAspect.class.getName() + ".echecs";

	// Une méthode annotée @LogMetier est écrite par LogsMetierAspect, avec ses champs : pas de doublon.
	@Around("@within(com.example.compteunique.logging.Loggable) && execution(public * *(..))"
			+ " && !@annotation(com.example.compteunique.logging.LogMetier)")
	public Object logMethode(ProceedingJoinPoint jointPoint) throws Throwable {
		String methode = jointPoint.getSignature().toShortString();
		long debut = System.currentTimeMillis();
		ContexteMdc pendant = ContexteMdc.ouvrir().avec("layer", "service");
		try (pendant) {
			log.debug("{} : debut", methode);
			Object resultat = jointPoint.proceed();
			log.debug("{} : fin ({} ms)", methode, System.currentTimeMillis() - debut);
			return resultat;
		} catch (Throwable erreur) {
			Echec echec = new Echec(methode, System.currentTimeMillis() - debut, erreur.getClass().getSimpleName());
			if (erreur instanceof NatureEchec nature && nature.simulee()) {
				echec.ecrire(false); // outil de recette (PO 10/12/2026) : la ligne de l'action suffit
			} else if (!differer(echec, erreur)) {
				echec.ecrire(true);
			}
			throw erreur;
		}
	}

	/**
	 * CU-543 (PO 09/12/2026) : un échec levé par une exception de l'application pendant une requête HTTP n'est jugé
	 * qu'à la fin de la requête (ecrireEchecsEnAttente) : refus métier (réponse 4xx, déjà porté par la ligne de
	 * l'action) → debug ; panne (5xx) → warn. Erreur imprévue (Java, Spring, base...) ou hors requête (Kafka, tâche
	 * planifiée) : warn tout de suite.
	 */
	private static boolean differer(Echec echec, Throwable erreur) {
		RequestAttributes requete = RequestContextHolder.getRequestAttributes();
		if (requete == null || !erreur.getClass().getName().startsWith(PAQUET_APPLICATION)) {
			return false;
		}
		@SuppressWarnings("unchecked")
		List<Echec> enAttente = (List<Echec>) requete.getAttribute(ATTRIBUT_ECHECS, RequestAttributes.SCOPE_REQUEST);
		if (enAttente == null) {
			enAttente = new ArrayList<>();
			requete.setAttribute(ATTRIBUT_ECHECS, enAttente, RequestAttributes.SCOPE_REQUEST);
		}
		enAttente.add(echec);
		return true;
	}

	/** Fin de la requête (RequestLoggingInterceptor) : les échecs en attente, en warn si la réponse est une panne. */
	static void ecrireEchecsEnAttente(HttpServletRequest requete, int statut) {
		Object enAttente = requete.getAttribute(ATTRIBUT_ECHECS);
		if (enAttente instanceof List<?> echecs) {
			requete.removeAttribute(ATTRIBUT_ECHECS);
			echecs.forEach(echec -> ((Echec) echec).ecrire(statut >= 500));
		}
	}

	private record Echec(String methode, long duree, String err) {

		void ecrire(boolean alerte) {
			ContexteMdc contexte = ContexteMdc.ouvrir()
					.avec("layer", "service")
					.avec("err", err);
			try (contexte) {
				if (alerte) {
					log.warn("{} : echec ({} ms)", methode, duree);
				} else {
					log.debug("{} : echec ({} ms)", methode, duree);
				}
			}
		}

	}

}
