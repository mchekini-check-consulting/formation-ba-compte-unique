package com.example.compteunique.recette;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.datemetier.DateMetier;

// Outils de recette : GET /test/journal, les 100 dernières modifications faites depuis les pages /test/... (sans
// session). Absent en preprod et prod (interrupteur « Outils de test »).
@RestController
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class JournalRecetteController {

	private final JournalRecette journal;

	public JournalRecetteController(JournalRecette journal) {
		this.journal = journal;
	}

	public record Ligne(OffsetDateTime modifieeLe, String page, String objet, String avant, String apres) {
	}

	@GetMapping("/test/journal")
	public List<Ligne> journal() {
		return journal.dernieres().stream().map(m -> new Ligne(DateMetier.heureDeParis(m.getModifieeLe()),
				m.getPage(), m.getObjet(), m.getAvant(), m.getApres())).toList();
	}

}
