package com.example.compteunique.dossier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.compteunique.dossier.PartenaireIdentification.SansReponse;

// CU-573 : pièce et selfie d'une reprise demandés au partenaire par le serveur.
class PartenaireIdentificationTest {

	private final AtomicReference<String> recu = new AtomicReference<>();
	private final AtomicReference<String> reponse = new AtomicReference<>();
	private HttpServer serveur;
	private PartenaireIdentification partenaire;

	@BeforeEach
	void demarrer() throws IOException {
		serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		serveur.createContext("/stripe-identity", echange -> {
			recu.set(echange.getRequestURI().getPath() + " "
					+ new String(echange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] corps = reponse.get().getBytes(StandardCharsets.UTF_8);
			echange.getResponseHeaders().add("Content-Type", "application/json");
			echange.sendResponseHeaders(200, corps.length == 0 ? -1 : corps.length);
			echange.getResponseBody().write(corps);
			echange.close();
		});
		serveur.start();
		partenaire = new PartenaireIdentification("http://localhost:" + serveur.getAddress().getPort());
	}

	@AfterEach
	void arreter() {
		serveur.stop(0);
	}

	@Test
	void laPieceEstCompareeALaSaisieEnregistreeParLeServeur() {
		reponse.set("{\"id\":1,\"statut\":\"VERIFIE\",\"suite\":\"POURSUIVRE\"}");
		assertThat(partenaire.verifierPiece("r-1", ExempleIdentite.identite(), "PIECE_VALIDE").suite())
				.isEqualTo("POURSUIVRE");
		assertThat(recu.get()).startsWith("/stripe-identity/verifications-document").contains("\"dossierId\":\"r-1\"",
				"\"recto\":\"PIECE_VALIDE\"", "\"prenoms\":\"Marie Claire\"", "\"dateExpiration\":\"2031-06-30\"");
	}

	@Test
	void selfieEnvoyeOuDejaEnregistreParLOutilDeRecette() {
		reponse.set("{\"resultat\":\"NON_CORRESPONDANCE\",\"suite\":\"ANNULER\"}");
		assertThat(partenaire.verifierSelfie("r-1", "SELFIE_DIFFERENT").suite()).isEqualTo("ANNULER");
		assertThatThrownBy(() -> partenaire.verifierSelfie("r-1", null)).isInstanceOf(SansReponse.class);
		reponse.set("{\"resultat\":\"CORRESPONDANCE\"}");
		assertThat(partenaire.verifierSelfie("r-1", null).suite()).isEqualTo("POURSUIVRE");
		assertThat(recu.get()).startsWith("/stripe-identity/verifications-selfie/r-1/dernier");
	}

	@Test
	void sansAdresseNiReponseRienNEstValide() {
		reponse.set("");
		assertThatThrownBy(() -> partenaire.verifierSelfie("r-1", "SELFIE_CONFORME")).isInstanceOf(SansReponse.class);
		serveur.stop(0);
		assertThatThrownBy(() -> partenaire.verifierSelfie("r-1", "SELFIE_CONFORME")).isInstanceOf(SansReponse.class);
		PartenaireIdentification sansAdresse = new PartenaireIdentification(""); // preprod et prod
		assertThatThrownBy(() -> sansAdresse.verifierSelfie("r-1", "SELFIE_CONFORME")).isInstanceOf(SansReponse.class);
	}

}
