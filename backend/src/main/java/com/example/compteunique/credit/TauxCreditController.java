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

import com.example.compteunique.credit.TauxCredit.Etat;
import com.example.compteunique.credit.TauxCredit.TauxCreditInvalide;
import com.example.compteunique.credit.TauxCredit.TauxCreditNonModifiable;

// CU-355 : taux du crédit de test, section de la page /test/parametres (sans session).
// GET  /test/taux-credit                 : {enVigueur, produit, tauxDeTest, modifiable}
// PUT  /test/taux-credit                 : {tauxNominalPct, tauxAssurancePct} (journal de recette)
// POST /test/taux-credit/taux-du-produit : revenir aux taux du produit
// Absentes en preprod et prod (TAUX_USURE_MODIFIABLE=false, helm.yaml, et ProtectionFonctionsDeTest : 404).
@RestController
@RequestMapping("/test/taux-credit")
@ConditionalOnProperty(name = "app.test.taux-usure-modifiable", havingValue = "true")
public class TauxCreditController {

	private final TauxCredit taux;

	public TauxCreditController(TauxCredit taux) {
		this.taux = taux;
	}

	public record NouveauxTaux(BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat lire() {
		return taux.etat();
	}

	@PutMapping
	public Etat fixer(@RequestBody(required = false) NouveauxTaux nouveaux) {
		return nouveaux == null ? taux.fixer(null, null)
				: taux.fixer(nouveaux.tauxNominalPct(), nouveaux.tauxAssurancePct());
	}

	@PostMapping("/taux-du-produit")
	public Etat revenirAuxTauxDuProduit() {
		return taux.revenirAuxTauxDuProduit();
	}

	@ExceptionHandler(TauxCreditNonModifiable.class)
	public ResponseEntity<Refus> nonModifiable(TauxCreditNonModifiable refus) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(TauxCreditInvalide.class)
	public ResponseEntity<Refus> invalide(TauxCreditInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

}
