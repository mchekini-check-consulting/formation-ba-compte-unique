package com.example.compteunique.conformite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.conformite.ServiceSanctions.Identite;
import com.example.compteunique.conformite.ServiceSanctions.Resultat;
import com.example.compteunique.conformite.ServiceSanctions.SansReponse;

// CU-10 : appel du bouchon existant (bouchons-identite) par le serveur.
class ServiceSanctionsHttpTest {

	private static final Identite IDENTITE = new Identite("Martin", "Léa", LocalDate.of(1990, 5, 14), "FRANCE", "PEP");

	private final AtomicReference<String> recu = new AtomicReference<>();
	private final AtomicReference<String> reponse = new AtomicReference<>();
	private final AtomicReference<Integer> code = new AtomicReference<>(200);
	private final AtomicReference<Long> attente = new AtomicReference<>(0L);
	private HttpServer serveur;

	@BeforeEach
	void demarrer() throws IOException {
		serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		serveur.createContext("/sanctions-pep/controles", echange -> {
			recu.set(new String(echange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			try {
				Thread.sleep(attente.get());
			} catch (InterruptedException interruption) {
				Thread.currentThread().interrupt();
			}
			byte[] corps = reponse.get().getBytes(StandardCharsets.UTF_8);
			echange.getResponseHeaders().add("Content-Type", "application/json");
			echange.sendResponseHeaders(code.get(), corps.length);
			echange.getResponseBody().write(corps);
			echange.close();
		});
		serveur.start();
	}

	@AfterEach
	void arreter() {
		serveur.stop(0);
	}

	private ServiceSanctionsHttp service(Duration delai) {
		return new ServiceSanctionsHttp("http://localhost:" + serveur.getAddress().getPort(), delai);
	}

	@Test
	@DisplayName("Résultat du bouchon lu ; identité et cas de test envoyés comme le fait l'ouverture de compte")
	void resultat() {
		reponse.set("{\"resultat\":\"CORRESPONDANCE_PEP\",\"suite\":\"ANNULER\",\"statutDossier\":\"ANNULE\",\"message\":\"x\"}");

		assertThat(service(Duration.ofSeconds(5)).interroger(IDENTITE)).isEqualTo(Resultat.CORRESPONDANCE_PEP);

		assertThat(recu.get()).contains("\"nomNaissance\":\"Martin\"").contains("\"dateNaissance\":\"1990-05-14\"")
				.contains("\"casDeTest\":\"PEP\"");
	}

	@Test
	@DisplayName("Erreur, réponse vide ou inconnue, délai dépassé, adresse absente : sans réponse")
	void sansReponse() {
		ServiceSanctionsHttp service = service(Duration.ofSeconds(5));
		for (String corps : new String[] { "{}", "{\"resultat\":\"AUTRE\"}", "pas du json" }) {
			reponse.set(corps);
			assertThatThrownBy(() -> service.interroger(IDENTITE)).isInstanceOf(SansReponse.class);
		}
		reponse.set("{\"resultat\":\"AUCUNE_CORRESPONDANCE\"}");
		code.set(503);
		assertThatThrownBy(() -> service.interroger(IDENTITE)).isInstanceOf(SansReponse.class);
		code.set(200);
		attente.set(1500L);
		ServiceSanctionsHttp presse = service(Duration.ofMillis(200));
		assertThatThrownBy(() -> presse.interroger(IDENTITE)).isInstanceOf(SansReponse.class);
		ServiceSanctionsHttp sansAdresse = new ServiceSanctionsHttp("", Duration.ofSeconds(1));
		assertThatThrownBy(() -> sansAdresse.interroger(IDENTITE)).isInstanceOf(SansReponse.class);
	}

}
