package com.example.compteunique.conformite;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appel du service de contrôle par le serveur (PO, 30/11/2026 : jamais par le navigateur, qui pourrait falsifier le
 * résultat). Adresse : app.conformite.url-controle (bouchons-identite en dev et qualif), 5 secondes au plus par essai.
 * Sans adresse, aucun résultat : aucune souscription n'est alors validée.
 */
@Component
class ServiceSanctionsHttp implements ServiceSanctions {

	private final RestClient client;

	ServiceSanctionsHttp(@Value("${app.conformite.url-controle:}") String url,
			@Value("${app.conformite.delai:5s}") Duration delai) {
		JdkClientHttpRequestFactory requetes = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(delai).build());
		requetes.setReadTimeout(delai);
		this.client = url.isBlank() ? null : RestClient.builder().baseUrl(url).requestFactory(requetes).build();
	}

	record Reponse(Resultat resultat) {
	}

	@Override
	@SuppressWarnings("PMD.AvoidCatchingGenericException") // toute erreur d'appel est une absence de réponse
	public Resultat interroger(Identite identite) {
		if (client == null) {
			throw new SansReponse(null);
		}
		Reponse reponse;
		try {
			reponse = client.post().uri("/sanctions-pep/controles").contentType(MediaType.APPLICATION_JSON).body(identite)
					.retrieve().body(Reponse.class);
		} catch (RuntimeException erreur) {
			throw new SansReponse(erreur);
		}
		if (reponse == null || reponse.resultat() == null) {
			throw new SansReponse(null);
		}
		return reponse.resultat();
	}

}
