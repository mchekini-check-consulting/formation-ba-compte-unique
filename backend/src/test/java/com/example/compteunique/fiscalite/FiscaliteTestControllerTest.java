package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.BaremesImpot.Annee;
import com.example.compteunique.fiscalite.BaremesImpot.Tranche;

// CU-545 (PER-26) : outils de recette /test/fiscalite (barème et avis d'imposition fictifs).
class FiscaliteTestControllerTest {

	private final BaremesImpot baremes = mock(BaremesImpot.class);
	private final FiscaliteTestController routes = new FiscaliteTestController(baremes);

	@Test
	@DisplayName("Barème : lecture de toutes les années et enregistrement d'une année")
	void bareme() {
		List<Annee> annees = List.of(new Annee(2025, List.of(new Tranche(0, 0))));
		List<Tranche> tranches = List.of(new Tranche(0, 0));
		when(baremes.annees()).thenReturn(annees);
		when(baremes.enregistrer(2026, tranches)).thenReturn(new Annee(2026, tranches));

		assertThat(routes.bareme()).isSameAs(annees);
		assertThat(routes.enregistrer(2026, tranches)).isEqualTo(new Annee(2026, tranches));
		var refus = routes.refus(new DemandeRefusee(HttpStatus.BAD_REQUEST, "La première tranche commence à 0 €."));
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(refus.getBody()).containsEntry("message", "La première tranche commence à 0 €.");
	}

	@Test
	@DisplayName("Les 9 avis fictifs existent, sont des PDF marqués SPÉCIMEN, téléchargés en pièce jointe")
	void avisFictifs() throws IOException {
		assertThat(routes.avisFictifs()).hasSize(9).extracting(FiscaliteTestController.AvisFictif::fichier)
				.contains("avis-fictif-scanne-2025.pdf", "document-fictif-non-avis.pdf", "avis-fictif-scanne-flou-leger-2025.pdf",
						"avis-fictif-scanne-flou-moyen-2025.pdf", "avis-fictif-scanne-basse-resolution-2025.pdf");
		for (var avis : routes.avisFictifs()) {
			var reponse = routes.avisFictif(avis.fichier());
			assertThat(reponse.getStatusCode()).isEqualTo(HttpStatus.OK);
			assertThat(reponse.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
			assertThat(reponse.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).startsWith("attachment")
					.contains(avis.fichier());
			byte[] pdf = reponse.getBody();
			assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
			assertThat(pdf.length).isLessThan(250_000); // image floue : se compresse moins bien
		}
	}

	@Test
	@DisplayName("Seuls les fichiers de la liste sont servis : tout autre nom (ou chemin) donne 404")
	void autreFichier() throws IOException {
		assertThat(routes.avisFictif("../application.yaml").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(routes.avisFictif("inconnu.pdf").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
