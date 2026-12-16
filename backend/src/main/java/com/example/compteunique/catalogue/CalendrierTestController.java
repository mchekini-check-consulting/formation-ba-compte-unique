package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.catalogue.CalendrierBourse.CalendrierInvalide;
import com.example.compteunique.catalogue.CalendrierBourse.JourNonOuvreVue;
import com.example.compteunique.recette.JournalRecette;

// TECH-18 : rubrique « Jours non ouvrés » de la page de test /test/parametres (sans session, comme les autres /test/...).
// GET    /test/calendrier          : les jours non ouvrés, du plus ancien au plus récent.
// POST   /test/calendrier          : ajouter {jour: "2028-12-25", libelle: "Noël"} (journal de recette).
// DELETE /test/calendrier/{jour}   : retirer un jour (journal de recette) ; 404 s'il n'y est pas.
// Absent en preprod et prod (CATALOGUE_SIMULE=false, helm.yaml, et ProtectionFonctionsDeTest : 404) : le calendrier y est
// complété par une migration.
@RestController
@RequestMapping("/test/calendrier")
@ConditionalOnProperty(name = "app.test.catalogue-simule", havingValue = "true")
public class CalendrierTestController {

	private static final String PAGE = "/test/parametres";
	private static final String OBJET = "Jour non ouvré";

	private final CalendrierBourse calendrier;
	private final JournalRecette journal;

	public CalendrierTestController(CalendrierBourse calendrier, JournalRecette journal) {
		this.calendrier = calendrier;
		this.journal = journal;
	}

	public record Refus(String message) {
	}

	@GetMapping
	public List<JourNonOuvreVue> lire() {
		return calendrier.joursNonOuvres();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public JourNonOuvreVue ajouter(@RequestBody JourNonOuvreVue demande) {
		JourNonOuvreVue ajoute = calendrier.ajouter(demande.jour(), demande.libelle());
		journal.enregistrer(PAGE, OBJET, null, ajoute.jour() + " " + ajoute.libelle());
		return ajoute;
	}

	@DeleteMapping("/{jour}")
	public ResponseEntity<Void> retirer(@PathVariable LocalDate jour) {
		if (!calendrier.retirer(jour)) {
			return ResponseEntity.notFound().build();
		}
		journal.enregistrer(PAGE, OBJET, jour.toString(), null);
		return ResponseEntity.noContent().build();
	}

	@ExceptionHandler(CalendrierInvalide.class)
	public ResponseEntity<Refus> invalide(CalendrierInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

}
