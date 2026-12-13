package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.recette.BouchonSelfie.SansReponse;

// Outils de recette (PO, 13/12/2026) : appel du bouchon selfie existant (bouchons-identite) par le serveur.
class BouchonSelfieHttpTest {

	private final AtomicReference<String> recu = new AtomicReference<>();
	private final AtomicReference<String> reponse = new AtomicReference<>("[]");
	private final AtomicReference<Integer> code = new AtomicReference<>(200);
	private HttpServer serveur;

	@BeforeEach
	void demarrer() throws IOException {
		serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		serveur.createContext("/stripe-identity/recette/presences-en-attente", this::repondre);
		serveur.createContext("/stripe-identity/verifications-selfie", this::repondre);
		serveur.start();
	}

	private void repondre(HttpExchange echange) throws IOException {
		recu.set(new String(echange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
		byte[] corps = reponse.get().getBytes(StandardCharsets.UTF_8);
		echange.getResponseHeaders().add("Content-Type", "application/json");
		echange.sendResponseHeaders(code.get(), corps.length == 0 ? -1 : corps.length);
		if (corps.length > 0) {
			echange.getResponseBody().write(corps);
		}
		echange.close();
	}

	@AfterEach
	void arreter() {
		serveur.stop(0);
	}

	private BouchonSelfieHttp bouchon() {
		return new BouchonSelfieHttp("http://localhost:" + serveur.getAddress().getPort());
	}

	@Test
	@DisplayName("Liste des dossiers en attente lue au bouchon")
	void presencesEnAttente() {
		reponse.set("[{\"dossierId\":\"ref-1\",\"pieceVerifieeLe\":\"2026-12-13T09:00:00Z\"}]");
		assertThat(bouchon().presencesEnAttente()).singleElement()
				.satisfies(e -> assertThat(e.dossierId()).isEqualTo("ref-1"));
	}

	@Test
	@DisplayName("Selfie conforme demandé avec le code de test SELFIE_CONFORME")
	void selfieConforme() {
		reponse.set("{\"resultat\":\"CORRESPONDANCE\",\"score\":96}");
		assertThat(bouchon().selfieConforme("ref-1")).isEqualTo("CORRESPONDANCE");
		assertThat(recu.get()).contains("\"dossierId\":\"ref-1\"").contains("\"selfie\":\"SELFIE_CONFORME\"");
	}

	@Test
	@DisplayName("Erreur, réponse vide ou adresse absente (preprod, prod) : sans réponse")
	void sansReponse() {
		code.set(500);
		assertThatThrownBy(() -> bouchon().presencesEnAttente()).isInstanceOf(SansReponse.class);
		assertThatThrownBy(() -> bouchon().selfieConforme("ref-1")).isInstanceOf(SansReponse.class);
		code.set(200);
		reponse.set("");
		assertThatThrownBy(() -> bouchon().selfieConforme("ref-1")).isInstanceOf(SansReponse.class);
		assertThat(bouchon().presencesEnAttente()).isEmpty();
		assertThatThrownBy(() -> new BouchonSelfieHttp("").presencesEnAttente()).isInstanceOf(SansReponse.class);
	}

}
