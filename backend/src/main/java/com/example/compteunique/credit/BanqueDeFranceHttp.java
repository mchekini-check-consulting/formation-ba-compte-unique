package com.example.compteunique.credit;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * CU-367 : appel du service de la Banque de France par le serveur (adresse : app.credit.banque-de-france-url ;
 * bouchons-identite en local, dev et qualif ; vide en preprod et prod : indisponible). 5 secondes au plus.
 */
@Component
class BanqueDeFranceHttp implements BanqueDeFrance {

	private static final Duration DELAI = Duration.ofSeconds(5);
	private static final Set<String> CAS_DE_TEST = Set.of("SANS_INCIDENT", "INCIDENT", "INDISPONIBLE");

	private final RestClient client;

	BanqueDeFranceHttp(@Value("${app.credit.banque-de-france-url:}") String url) {
		JdkClientHttpRequestFactory requetes = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(DELAI).build());
		requetes.setReadTimeout(DELAI);
		this.client = url.isBlank() ? null : RestClient.builder().baseUrl(url).requestFactory(requetes).build();
	}

	record Consultation(String demandeId, String nom, String prenoms, LocalDate dateNaissance, String casDeTest) {
	}

	record Reponse(String resultat) {
	}

	@Override
	@SuppressWarnings("PMD.AvoidCatchingGenericException") // toute erreur d'appel est une absence de réponse
	public Resultat consulter(String demandeId, Personne personne, String casDeTest) {
		if (client == null) {
			return Resultat.INDISPONIBLE;
		}
		try {
			Reponse reponse = client.post().uri("/banque-de-france/consultations")
					.contentType(MediaType.APPLICATION_JSON)
					.body(new Consultation(demandeId, personne.nom(), personne.prenoms(), personne.dateNaissance(),
							CAS_DE_TEST.contains(casDeTest) ? casDeTest : null))
					.retrieve().body(Reponse.class);
			return reponse == null || reponse.resultat() == null ? Resultat.INDISPONIBLE
					: Resultat.valueOf(reponse.resultat());
		} catch (RuntimeException erreur) {
			return Resultat.INDISPONIBLE;
		}
	}

}
