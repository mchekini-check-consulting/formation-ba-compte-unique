package com.example.compteunique.recette;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appel du bouchon d'identification par le serveur (adresse : app.recette.bouchons-identite-url ; vide en preprod et
 * prod, aucun appel). 5 secondes au plus.
 */
@Component
class BouchonSelfieHttp implements BouchonSelfie {

	static final String SELFIE_CONFORME = "SELFIE_CONFORME";
	private static final Duration DELAI = Duration.ofSeconds(5);

	private final RestClient client;

	BouchonSelfieHttp(@Value("${app.recette.bouchons-identite-url:}") String url) {
		JdkClientHttpRequestFactory requetes = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(DELAI).build());
		requetes.setReadTimeout(DELAI);
		this.client = url.isBlank() ? null : RestClient.builder().baseUrl(url).requestFactory(requetes).build();
	}

	record DemandeSelfie(String dossierId, String selfie) {
	}

	record ReponseSelfie(String resultat) {
	}

	@Override
	@SuppressWarnings("PMD.AvoidCatchingGenericException") // toute erreur d'appel est une absence de réponse
	public List<EnAttente> presencesEnAttente() {
		try {
			EnAttente[] liste = client().get().uri("/stripe-identity/recette/presences-en-attente").retrieve()
					.body(EnAttente[].class);
			return liste == null ? List.of() : Arrays.asList(liste);
		} catch (RuntimeException erreur) {
			throw new SansReponse(erreur);
		}
	}

	@Override
	@SuppressWarnings("PMD.AvoidCatchingGenericException") // toute erreur d'appel est une absence de réponse
	public String selfieConforme(String dossierId) {
		ReponseSelfie reponse;
		try {
			reponse = client().post().uri("/stripe-identity/verifications-selfie")
					.contentType(MediaType.APPLICATION_JSON).body(new DemandeSelfie(dossierId, SELFIE_CONFORME))
					.retrieve().body(ReponseSelfie.class);
		} catch (RuntimeException erreur) {
			throw new SansReponse(erreur);
		}
		if (reponse == null) {
			throw new SansReponse(null);
		}
		return reponse.resultat();
	}

	private RestClient client() {
		if (client == null) {
			throw new SansReponse(null);
		}
		return client;
	}

}
