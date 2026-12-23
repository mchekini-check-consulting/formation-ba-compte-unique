package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import com.example.compteunique.dossier.Categories.StatutDossier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.dossier.RepriseDossier;
import com.example.compteunique.dossier.RepriseDossierRepository;
import com.example.compteunique.recette.BouchonSelfie.EnAttente;
import com.example.compteunique.recette.PresenceTest.DossierEnAttente;

// Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence ».
class PresenceTestTest {

	private static final OffsetDateTime HIER = OffsetDateTime.of(2026, 12, 12, 9, 0, 0, 0, ZoneOffset.UTC);
	private static final OffsetDateTime AUJOURDHUI = HIER.plusDays(1);

	private final BouchonSelfie bouchon = mock(BouchonSelfie.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final RepriseDossierRepository reprises = mock(RepriseDossierRepository.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final PresenceTest presence = new PresenceTest(bouchon, dossiers, reprises, journal);

	private static Dossier dossier(String reference, OffsetDateTime saisiLe) {
		Dossier dossier = mock(Dossier.class);
		when(dossier.getReference()).thenReturn(reference);
		when(dossier.getSaisiLe()).thenReturn(saisiLe);
		return dossier;
	}

	private void enAttente(String... references) {
		List<EnAttente> liste = java.util.Arrays.stream(references).map(r -> new EnAttente(r, HIER)).toList();
		when(bouchon.presencesEnAttente()).thenReturn(liste);
		List<Dossier> enCours = java.util.Arrays.stream(references).filter(r -> !r.startsWith("annule"))
				.map(r -> dossier(r, "ref-recent".equals(r) ? AUJOURDHUI : HIER)).toList();
		when(dossiers.findByReferenceInAndStatut(List.of(references), StatutDossier.EN_COURS_DE_VERIFICATION))
				.thenReturn(enCours);
	}

	@Test
	@DisplayName("Liste : dossiers encore en cours, référence et date de début, les plus récents d'abord")
	void listeDesDossiersBloques() {
		enAttente("ref-ancien", "annule-1", "ref-recent");
		assertThat(presence.enAttente()).containsExactly(new DossierEnAttente("ref-recent", AUJOURDHUI),
				new DossierEnAttente("ref-ancien", HIER));
	}

	@Test
	@DisplayName("CU-573 : une reprise en attente du selfie est listée sous sa propre référence")
	void repriseEnAttente() {
		enAttente("annule-1");
		RepriseDossier reprise = mock(RepriseDossier.class);
		when(reprise.getReference()).thenReturn("annule-1");
		when(reprise.getCreeeLe()).thenReturn(AUJOURDHUI);
		when(reprises.findByReferenceInAndCreeeLeAfter(eq(List.of("annule-1")), any())).thenReturn(List.of(reprise));
		assertThat(presence.enAttente()).containsExactly(new DossierEnAttente("annule-1", AUJOURDHUI));
	}

	@Test
	@DisplayName("Aucun dossier en attente au bouchon : la base n'est pas lue")
	void listeVide() {
		when(bouchon.presencesEnAttente()).thenReturn(List.of());
		assertThat(presence.enAttente()).isEmpty();
		verifyNoInteractions(dossiers);
	}

	@Test
	@DisplayName("« Passer » : selfie conforme enregistré par le bouchon existant, et inscrit au journal de recette")
	void passer() {
		enAttente("ref-recent");
		when(bouchon.selfieConforme("ref-recent")).thenReturn("CORRESPONDANCE");
		presence.passer("ref-recent");
		verify(journal).enregistrer(eq("/test/presence"), eq("Dossier ref-recent : vérification de présence"),
				eq("en attente"), eq("passée (selfie conforme simulé)"));
	}

	@Test
	@DisplayName("« Passer » un dossier qui n'attend pas le selfie : 404, rien n'est enregistré")
	void dossierPasEnAttente() {
		enAttente("ref-recent", "annule-1");
		assertThatThrownBy(() -> presence.passer("annule-1")).isInstanceOfSatisfying(ResponseStatusException.class,
				e -> {
					assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
					assertThat(e.getReason()).isEqualTo(PresenceTest.PAS_EN_ATTENTE);
				});
		verify(bouchon, never()).selfieConforme(anyString());
		verify(journal, never()).enregistrer(anyString(), anyString(), any(), any());
	}

	@Test
	@DisplayName("Réponse inattendue du bouchon : rien n'est inscrit au journal")
	void reponseInattendue() {
		enAttente("ref-recent");
		when(bouchon.selfieConforme("ref-recent")).thenReturn("NON_CORRESPONDANCE");
		assertThatThrownBy(() -> presence.passer("ref-recent")).isInstanceOf(BouchonSelfie.SansReponse.class);
		verify(journal, never()).enregistrer(anyString(), anyString(), any(), any());
	}

	@Test
	@DisplayName("Routes : liste, « Passer » (204) et bouchon sans réponse (503 avec un message)")
	void routes() {
		PresenceTest service = mock(PresenceTest.class);
		PresenceTestController routes = new PresenceTestController(service);
		when(service.enAttente()).thenReturn(List.of(new DossierEnAttente("ref-1", HIER)));
		assertThat(routes.enAttente()).hasSize(1);
		assertThat(routes.passer("ref-1").getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		verify(service).passer("ref-1");
		ResponseEntity<PresenceTestController.Refus> refus = routes.sansReponse();
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(refus.getBody().message()).isEqualTo(PresenceTestController.BOUCHON_SANS_REPONSE);
	}

}
