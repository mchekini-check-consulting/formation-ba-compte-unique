package com.example.compteunique.recette;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.conformite.ServiceSanctions;
import com.example.compteunique.dossier.Categories.MotifAnnulation;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;

// Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence » contre un vrai PostgreSQL, sans session.
// Le bouchon d'identification est simulé (BouchonSelfieHttpTest teste l'appel lui-même).
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PresenceTestIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;

	@Autowired
	private DossierService dossierService;

	@MockitoBean
	private BouchonSelfie bouchon;

	@MockitoBean
	private ServiceSanctions sanctions;

	private static IdentiteRequete identite(String nom) {
		return new IdentiteRequete("Mme", nom, null, "Test", LocalDate.of(1990, 5, 14), "Lyon", PaysNaissance.FRANCE,
				Nationalite.FRANCE, "1 rue de Test", null, "69003", "Lyon", "France", nom.toLowerCase() + "@exemple.fr",
				"06 00 00 00 00", null, TypePiece.CARTE_NATIONALE_IDENTITE, "TEST" + nom.length() + nom.hashCode(),
				LocalDate.now().plusYears(5));
	}

	@Test
	@DisplayName("Liste sans donnée personnelle, « Passer » (selfie conforme + journal), dossier annulé refusé (404)")
	void parcoursDeLOutil() throws Exception {
		dossierService.renseignerIdentite("presence-en-cours", identite("Presenceun"));
		dossierService.renseignerIdentite("presence-annule", identite("Presencedeux"));
		dossierService.annuler("presence-annule", MotifAnnulation.CONTROLE_AUTOMATIQUE);
		OffsetDateTime hier = OffsetDateTime.now().minusDays(1);
		when(bouchon.presencesEnAttente()).thenReturn(List.of(new BouchonSelfie.EnAttente("presence-en-cours", hier),
				new BouchonSelfie.EnAttente("presence-annule", hier), new BouchonSelfie.EnAttente("inconnu", hier)));
		when(bouchon.selfieConforme("presence-en-cours")).thenReturn("CORRESPONDANCE");

		http.perform(get("/test/presence")).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].reference").value("presence-en-cours"))
				.andExpect(jsonPath("$[0].commenceLe").exists())
				.andExpect(jsonPath("$[0].nomNaissance").doesNotExist());

		http.perform(post("/test/presence/presence-annule/passer")).andExpect(status().isNotFound());
		verify(bouchon, never()).selfieConforme("presence-annule");

		http.perform(post("/test/presence/presence-en-cours/passer")).andExpect(status().isNoContent());
		verify(bouchon).selfieConforme("presence-en-cours");
		http.perform(get("/test/journal")).andExpect(jsonPath("$[0].page").value("/test/presence"))
				.andExpect(jsonPath("$[0].objet").value("Dossier presence-en-cours : vérification de présence"))
				.andExpect(jsonPath("$[0].apres").value("passée (selfie conforme simulé)"));
	}

	@Test
	@DisplayName("Bouchon sans réponse : 503 avec un message, rien au journal")
	void bouchonSansReponse() throws Exception {
		when(bouchon.presencesEnAttente()).thenThrow(new BouchonSelfie.SansReponse(null));
		http.perform(get("/test/presence")).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.message").value(PresenceTestController.BOUCHON_SANS_REPONSE));
		verify(bouchon, never()).selfieConforme(anyString());
	}

}
