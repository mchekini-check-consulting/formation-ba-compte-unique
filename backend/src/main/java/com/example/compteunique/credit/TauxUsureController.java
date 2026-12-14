package com.example.compteunique.credit;

import java.math.BigDecimal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.credit.TauxUsure.Etat;
import com.example.compteunique.credit.TauxUsure.TauxInvalide;
import com.example.compteunique.credit.TauxUsure.TauxUsureNonModifiable;

// CU-374 : taux d'usure, section de la page de test /test/parametres (sans session, comme les autres /test/...).
// L'offre de prêt (CU-368) n'appellera pas ces routes : elle utilisera directement TauxUsure.enVigueur().
// GET  /test/taux-usure               : {tauxPct, tauxOfficielPct, tauxDeTest, modifiable}.
// PUT  /test/taux-usure               : fixer un taux de test {tauxPct} (journal de recette).
// POST /test/taux-usure/taux-officiel : revenir au taux officiel.
// Absentes en preprod et prod (TAUX_USURE_MODIFIABLE=false, helm.yaml, et ProtectionFonctionsDeTest : 404) ; le
// service y refuse aussi tout changement (403 si appelé).
@RestController
@RequestMapping("/test/taux-usure")
@ConditionalOnProperty(name = "app.test.taux-usure-modifiable", havingValue = "true")
public class TauxUsureController {

	private final TauxUsure tauxUsure;

	public TauxUsureController(TauxUsure tauxUsure) {
		this.tauxUsure = tauxUsure;
	}

	public record NouveauTaux(BigDecimal tauxPct) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat lire() {
		return tauxUsure.etat();
	}

	@PutMapping
	public Etat fixer(@RequestBody(required = false) NouveauTaux nouveau) {
		return tauxUsure.fixer(nouveau == null ? null : nouveau.tauxPct());
	}

	@PostMapping("/taux-officiel")
	public Etat revenirAuTauxOfficiel() {
		return tauxUsure.revenirAuTauxOfficiel();
	}

	@ExceptionHandler(TauxUsureNonModifiable.class)
	public ResponseEntity<Refus> nonModifiable(TauxUsureNonModifiable refus) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(TauxInvalide.class)
	public ResponseEntity<Refus> invalide(TauxInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

}
