package com.example.compteunique.dossier;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * CU-573 : pièce et selfie d'une reprise, demandés au partenaire par le serveur et non par le navigateur, qui pourrait
 * falsifier la saisie ou le résultat. Adresse : app.identification.url-partenaire (bouchons-identite en local, dev et
 * qualif ; vide en preprod et prod : toujours sans réponse). 5 secondes au plus.
 */
@Component
class PartenaireIdentification {

	static final String POURSUIVRE = "POURSUIVRE";
	static final String ANNULER = "ANNULER";
	private static final String CORRESPONDANCE = "CORRESPONDANCE";
	private static final String SELFIE = "/stripe-identity/verifications-selfie";
	private static final Duration DELAI = Duration.ofSeconds(5);

	private final RestClient client;

	PartenaireIdentification(@Value("${app.identification.url-partenaire:}") String url) {
		JdkClientHttpRequestFactory requetes = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(DELAI).build());
		requetes.setReadTimeout(DELAI);
		this.client = url.isBlank() ? null : RestClient.builder().baseUrl(url).requestFactory(requetes).build();
	}

	/** Ce que le parcours doit faire : POURSUIVRE, ANNULER, ou recommencer l'étape avec le message. */
	record Reponse(String suite, String motif, String message, String resultat) {
	}

	record Saisie(String nomNaissance, String prenoms, LocalDate dateNaissance, LocalDate dateExpiration,
			String typePiece, String nationalite) {
	}

	record DemandePiece(String dossierId, String recto, String verso, Saisie saisie) {
	}

	record DemandeSelfie(String dossierId, String selfie) {
	}

	/** code : pièce de test du bouchon (aucune image n'est envoyée). */
	Reponse verifierPiece(String reference, IdentiteRequete i, String code) {
		Saisie saisie = new Saisie(i.nomNaissance(), i.prenoms(), i.dateNaissance(), i.dateExpiration(),
				i.typePiece().name(), i.nationalite().name());
		return appeler(c -> c.post().uri("/stripe-identity/verifications-document")
				.contentType(MediaType.APPLICATION_JSON).body(new DemandePiece(reference, code, code, saisie)));
	}

	/**
	 * code : selfie de test du bouchon ; vide : relit le selfie déjà enregistré par « Passer la vérification de
	 * présence » (/test/presence), route qui n'existe qu'en local, dev et qualif.
	 */
	Reponse verifierSelfie(String reference, String code) {
		if (code != null) {
			return appeler(c -> c.post().uri(SELFIE).contentType(MediaType.APPLICATION_JSON)
					.body(new DemandeSelfie(reference, code)));
		}
		Reponse dernier = appeler(c -> c.get().uri(SELFIE + "/{reference}/dernier", reference));
		if (!CORRESPONDANCE.equals(dernier.resultat())) {
			throw new SansReponse(null);
		}
		return new Reponse(POURSUIVRE, null, null, dernier.resultat());
	}

	@SuppressWarnings("PMD.AvoidCatchingGenericException") // toute erreur d'appel est une absence de réponse
	private Reponse appeler(Function<RestClient, RestClient.RequestHeadersSpec<?>> requete) {
		if (client == null) {
			throw new SansReponse(null);
		}
		Reponse reponse;
		try {
			reponse = requete.apply(client).retrieve().body(Reponse.class);
		} catch (RuntimeException erreur) {
			throw new SansReponse(erreur);
		}
		if (reponse == null) {
			throw new SansReponse(null);
		}
		return reponse;
	}

	/** Le partenaire n'est pas configuré, ne répond pas ou répond autre chose. */
	static class SansReponse extends RuntimeException {

		private static final long serialVersionUID = 1L;

		SansReponse(Throwable cause) {
			super("partenaire d'identification sans réponse", cause);
		}

	}

}
