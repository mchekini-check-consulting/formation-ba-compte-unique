package com.example.compteunique.fiscalite;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.BaremesImpot.Annee;
import com.example.compteunique.fiscalite.BaremesImpot.Tranche;

// CU-545 (PER-26) : outils de recette, en test seulement (local, dev, qualif ; absents en preprod et prod).
// GET /test/fiscalite/bareme                  : barème de l'impôt de toutes les années de revenus
// PUT /test/fiscalite/bareme/{anneeRevenus}   : [{debutEuros, taux}] -> modifie l'année ou l'ajoute
// GET /test/fiscalite/avis-fictifs            : liste des avis d'imposition fictifs (SPÉCIMEN – FICTIF)
// GET /test/fiscalite/avis-fictifs/{fichier}  : le PDF à télécharger
@RestController
@RequestMapping("/test/fiscalite")
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class FiscaliteTestController {

	/** Un avis fictif : identités et numéros inventés ; « attendu » décrit le résultat de la lecture pour la recette. */
	public record AvisFictif(String fichier, String libelle, String attendu) {
	}

	static final List<AvisFictif> AVIS = List.of(
			new AvisFictif("avis-fictif-personne-seule-2025.pdf", "Personne seule, revenus 2025, PDF texte",
					"Plafond 4 710 € pour les versements de 2026, TMI 30 % (42 000 € pour 1 part)"),
			new AvisFictif("avis-fictif-couple-2025.pdf", "Couple, revenus 2025, deux plafonds",
					"Déclarant 1 : 6 180 €, déclarant 2 : 4 390 €, versements de 2026, TMI 30 % (78 000 € pour 2 parts)"),
			new AvisFictif("avis-fictif-scanne-2025.pdf", "Avis scanné (image sans texte), revenus 2025",
					"Lecture par OCR : plafond 3 950 € pour les versements de 2026, TMI 11 % (27 500 € pour 1 part)"),
			// Recette dev CU-545 : même avis scanné, de moins bonne qualité. Jamais une valeur fausse : exacte ou vide.
			new AvisFictif("avis-fictif-scanne-flou-leger-2025.pdf", "Avis scanné un peu flou (1 px), revenus 2025",
					"Lecture exacte par OCR : plafond 3 950 €, versements de 2026, TMI 11 %"),
			new AvisFictif("avis-fictif-scanne-flou-moyen-2025.pdf", "Avis scanné flou (2 px), revenus 2025",
					"Chaque valeur exacte (3 950 €, 2026, 11 %) ou vide, jamais fausse ; si rien n'est sûr : « Votre avis est "
							+ "trop flou pour être lu… »"),
			new AvisFictif("avis-fictif-scanne-basse-resolution-2025.pdf",
					"Avis scanné flou en basse résolution (résolution divisée par 2), revenus 2025",
					"Champs vides (« Plafond illisible sur votre avis : saisissez-le. ») ou message « trop flou » ; jamais "
							+ "une valeur fausse"),
			new AvisFictif("avis-fictif-revenus-2024.pdf", "Avis 2025 sur les revenus 2024 (plafond d'une année passée)",
					"Plafond 4 120 € pour les versements de 2025, TMI 30 % avec le barème 2024 (29 400 € pour 1 part ; 11 % avec "
							+ "celui de 2025)"),
			new AvisFictif("avis-fictif-sans-plafond-2025.pdf", "Avis sans ligne de plafond, revenus 2025",
					"Plafond vide à saisir, versements de 2026, TMI 11 % (18 000 € pour 1 part)"),
			new AvisFictif("document-fictif-non-avis.pdf", "PDF qui n'est pas un avis d'imposition",
					"Refusé : « Ce document n'est pas reconnu comme un avis d'imposition… »"));

	private static final String DOSSIER = "avis-fictifs/";

	private final BaremesImpot baremes;

	public FiscaliteTestController(BaremesImpot baremes) {
		this.baremes = baremes;
	}

	@GetMapping("/bareme")
	public List<Annee> bareme() {
		return baremes.annees();
	}

	@PutMapping("/bareme/{anneeRevenus}")
	public Annee enregistrer(@PathVariable int anneeRevenus, @RequestBody(required = false) List<Tranche> tranches) {
		return baremes.enregistrer(anneeRevenus, tranches);
	}

	@GetMapping("/avis-fictifs")
	public List<AvisFictif> avisFictifs() {
		return AVIS;
	}

	/** Seuls les fichiers de la liste sont servis (aucun chemin libre). */
	@GetMapping("/avis-fictifs/{fichier}")
	public ResponseEntity<byte[]> avisFictif(@PathVariable String fichier) throws IOException {
		if (AVIS.stream().noneMatch(a -> a.fichier().equals(fichier))) {
			return ResponseEntity.notFound().build();
		}
		byte[] pdf;
		try (InputStream in = new ClassPathResource(DOSSIER + fichier).getInputStream()) {
			pdf = in.readAllBytes();
		}
		return ResponseEntity.ok()
				.contentType(MediaType.APPLICATION_PDF)
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment().filename(fichier).build().toString())
				.body(pdf);
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Map<String, String>> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(Map.of("message", refus.getMessage()));
	}

}
