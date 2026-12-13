package com.example.bouchonsidentite.selfie;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Outils de recette (PO, 13/12/2026) contre un vrai PostgreSQL : un dossier dont la pièce est vérifiée attend le
// selfie ; le selfie conforme (route existante, comme le fait « Passer ») le retire de la liste, et l'écran de la
// cliente lit CORRESPONDANCE. Une indisponibilité technique le laisse en attente. make test-integration ; Docker requis.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RecetteSelfieIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	private void piece(String dossierId, String piece) throws Exception {
		mvc.perform(post("/stripe-identity/verifications-document").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"dossierId":"%s","recto":"%s","verso":"%s",
						"saisie":{"nomNaissance":"Test","prenoms":"Test","dateNaissance":"1990-05-14"}}"""
						.formatted(dossierId, piece, piece)))
				.andExpect(status().isOk());
	}

	private void selfie(String dossierId, String selfie) throws Exception {
		mvc.perform(post("/stripe-identity/verifications-selfie").contentType(MediaType.APPLICATION_JSON)
				.content("{\"dossierId\":\"%s\",\"selfie\":\"%s\"}".formatted(dossierId, selfie)))
				.andExpect(status().isOk());
	}

	@Test
	void dossierEnAttentePuisSelfieConforme() throws Exception {
		piece("it-attente", "PIECE_CONFORME_A_LA_SAISIE");
		piece("it-indisponible", "PIECE_CONFORME_A_LA_SAISIE");
		selfie("it-indisponible", "SERVICE_INDISPONIBLE");
		piece("it-illisible", "IMAGE_ILLISIBLE");
		piece("it-annule", "PIECE_CONFORME_A_LA_SAISIE");
		selfie("it-annule", "PHOTO_ECRAN");

		mvc.perform(get("/stripe-identity/recette/presences-en-attente")).andExpect(status().isOk())
				.andExpect(jsonPath("$[*].dossierId").value(Matchers.containsInAnyOrder("it-attente", "it-indisponible")))
				.andExpect(jsonPath("$[0].pieceVerifieeLe").exists());
		mvc.perform(get("/stripe-identity/verifications-selfie/it-attente/dernier"))
				.andExpect(jsonPath("$.resultat").value(Matchers.nullValue()));

		selfie("it-attente", "SELFIE_CONFORME");
		mvc.perform(get("/stripe-identity/verifications-selfie/it-attente/dernier"))
				.andExpect(jsonPath("$.resultat").value("CORRESPONDANCE"));
		mvc.perform(get("/stripe-identity/recette/presences-en-attente"))
				.andExpect(jsonPath("$[*].dossierId").value(Matchers.contains("it-indisponible")));
	}

}
