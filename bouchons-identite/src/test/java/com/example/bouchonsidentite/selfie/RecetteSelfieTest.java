package com.example.bouchonsidentite.selfie;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.domain.Limit;
import org.springframework.web.server.ResponseStatusException;

import com.example.bouchonsidentite.commun.StatutDossier;
import com.example.bouchonsidentite.document.StatutVerificationDocument;
import com.example.bouchonsidentite.selfie.VerificationSelfieRepository.PresenceEnAttente;

// Outils de recette (PO, 13/12/2026) : lecture des selfies pour « Passer la vérification de présence ».
class RecetteSelfieTest {

	private static final OffsetDateTime LE = OffsetDateTime.of(2026, 12, 13, 9, 0, 0, 0, ZoneOffset.UTC);

	private final VerificationSelfieRepository selfies = mock(VerificationSelfieRepository.class);
	private final RecetteSelfieService service = new RecetteSelfieService(selfies);
	private final RecetteSelfieController routes = new RecetteSelfieController(service);

	@Test
	void dernierResultatDuDossierOuRien() {
		when(selfies.findTopByDossierIdOrderByIdDesc("ref-1")).thenReturn(Optional.of(
				new VerificationSelfie("ref-1", ResultatSelfie.CORRESPONDANCE, 96, StatutDossier.EN_COURS_DE_VERIFICATION, LE)));
		when(selfies.findTopByDossierIdOrderByIdDesc("ref-2")).thenReturn(Optional.empty());
		assertThat(routes.dernier("ref-1").resultat()).isEqualTo(ResultatSelfie.CORRESPONDANCE);
		assertThat(routes.dernier("ref-2").resultat()).isNull();
		assertThatThrownBy(() -> routes.dernier(" ")).isInstanceOf(ResponseStatusException.class);
	}

	@Test
	void dossiersEnAttenteSansSelfieConclusif() {
		when(selfies.presencesEnAttente(eq(StatutVerificationDocument.VERIFIE), eq(ResultatSelfie.INDISPONIBILITE_TECHNIQUE),
				any(Limit.class))).thenReturn(List.of(new PresenceEnAttente("ref-1", LE)));
		assertThat(routes.enAttente()).containsExactly(new PresenceEnAttente("ref-1", LE));
	}

	@Test
	void routesSeulementEnTest() {
		ApplicationContextRunner contexte = new ApplicationContextRunner()
				.withBean(RecetteSelfieService.class, () -> service).withUserConfiguration(RecetteSelfieController.class);
		contexte.withPropertyValues("app.bouchon-recette.actif=true")
				.run(c -> assertThat(c).hasSingleBean(RecetteSelfieController.class));
		contexte.withPropertyValues("app.bouchon-recette.actif=false")
				.run(c -> assertThat(c).doesNotHaveBean(RecetteSelfieController.class));
		contexte.run(c -> assertThat(c).doesNotHaveBean(RecetteSelfieController.class));
	}

}
