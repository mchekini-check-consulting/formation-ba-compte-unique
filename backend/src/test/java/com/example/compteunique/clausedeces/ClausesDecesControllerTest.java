package com.example.compteunique.clausedeces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.clausedeces.AcceptationTestController.Choix;
import com.example.compteunique.clausedeces.AcceptationTestController.Ligne;
import com.example.compteunique.clausedeces.ClausesDeces.Consultation;
import com.example.compteunique.clausedeces.ClausesDeces.Demande;
import com.example.compteunique.clausedeces.ClausesDeces.Vue;
import com.example.compteunique.clausedeces.ClausesDecesController.DemandeSignature;

// CU-343 / CU-620 : routes /clauses-deces et /test/clauses-deces, codes HTTP des refus.
class ClausesDecesControllerTest {

	private final ClausesDeces service = mock(ClausesDeces.class);
	private final ClausesDecesController routes = new ClausesDecesController(service);

	@Test
	@DisplayName("Routes : consultation, saisie, code et signature transmis au service")
	void routes() {
		UUID id = UUID.randomUUID();
		Consultation page = mock(Consultation.class);
		Vue recap = mock(Vue.class);
		Vue signee = mock(Vue.class);
		Demande demande = new Demande(id, "AV-1", 1, TypeClause.AUCUN, List.of());
		when(service.consulter("jeton", "AV-1")).thenReturn(page);
		when(service.saisir("jeton", demande)).thenReturn(recap);
		when(service.envoyerCode("jeton", id)).thenReturn(recap);
		when(service.signer("jeton", id, "123456")).thenReturn(signee);

		assertThat(routes.consulter("jeton", "AV-1")).isSameAs(page);
		assertThat(routes.saisir("jeton", demande)).isSameAs(recap);
		assertThat(routes.code("jeton", id)).isSameAs(recap);
		assertThat(routes.signature("jeton", id, new DemandeSignature("123456"))).isSameAs(signee);
		routes.signature("jeton", id, null);
		verify(service).signer("jeton", id, null);
	}

	@Test
	@DisplayName("Refus : statut, message et fin du parcours ; sans session 401 ; sans compte courant 404")
	void refus() {
		var refus = routes.refus(new DemandeRefusee(HttpStatus.CONFLICT, ClausesDeces.CHANGEE, true));
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getBody().message()).isEqualTo(ClausesDeces.CHANGEE);
		assertThat(refus.getBody().termine()).isTrue();
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Règle 14 : date de naissance illisible : refus 400, valeur envoyée absente de la réponse et des logs")
	void dateIllisible(CapturedOutput logs) throws Exception {
		MockMvcBuilders.standaloneSetup(routes).build()
				.perform(post("/clauses-deces").contentType(MediaType.APPLICATION_JSON)
						.content("{\"beneficiaires\":[{\"nom\":\"Martin\",\"dateNaissance\":\"2010-13-45\"}]}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(Clause.BENEFICIAIRE_INCOMPLET));
		assertThat(logs.getAll()).doesNotContain("2010-13-45", "Martin");
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("Outil de test : rang, quote-part et acceptation seulement, jamais de nom")
	void outilDeTest() {
		AcceptationTest outil = mock(AcceptationTest.class);
		ClauseSignee clause = new ClauseSignee("AV-1", UUID.randomUUID(), 1,
				new Clause(TypeClause.NOMMEE, null, List.of(
						new Beneficiaire("Martin", "Léa", LocalDate.of(2010, 5, 1), new BigDecimal("60")),
						new Beneficiaire("Martin", "Hugo", LocalDate.of(2012, 3, 9), new BigDecimal("40")))),
				OffsetDateTime.now());
		clause.accepter(1, OffsetDateTime.now());
		when(outil.lire("AV-1")).thenReturn(clause);
		when(outil.choisir("AV-1", 2, true)).thenReturn(clause);
		AcceptationTestController test = new AcceptationTestController(outil);

		List<Ligne> attendu = List.of(new Ligne(1, new BigDecimal("60"), false), new Ligne(2, new BigDecimal("40"), true));
		assertThat(test.lire("AV-1")).isEqualTo(attendu);
		assertThat(test.choisir(new Choix("AV-1", 2, true))).isEqualTo(attendu);
		assertThat(test.refus(new DemandeRefusee(HttpStatus.NOT_FOUND, "m")).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
