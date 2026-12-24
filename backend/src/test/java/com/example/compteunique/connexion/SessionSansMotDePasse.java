package com.example.compteunique.connexion;

import java.time.OffsetDateTime;

import org.springframework.context.ApplicationContext;

import jakarta.servlet.http.Cookie;

/** Session ouverte directement en base : aucun mot de passe dans les tests. */
public final class SessionSansMotDePasse {

	private SessionSansMotDePasse() {
	}

	public static Cookie ouvrir(ApplicationContext application, String identifiant) {
		Long id = application.getBean(ConnexionService.class).idParIdentifiant(identifiant).orElseThrow();
		String jeton = SecretsAleatoires.nouveauJeton();
		application.getBean(SessionClientRepository.class)
				.save(new SessionClient(id, SecretsAleatoires.empreinte(jeton), OffsetDateTime.now()));
		return new Cookie(ConnexionController.COOKIE_SESSION, jeton);
	}

}
