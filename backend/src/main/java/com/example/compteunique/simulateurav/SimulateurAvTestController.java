package com.example.compteunique.simulateurav;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie;

// CU-548 / CU-549 : paramètres datés du simulateur d'assurance vie, section de /test/parametres (local, dev, qualif ;
// absente en preprod et prod : 404). Une version n'est jamais modifiée : on en ajoute une, datée.
// GET  /test/simulateur-av             : {fiscalite: [versions], simulateur: [versions]}, la plus récente d'abord
// POST /test/simulateur-av/fiscalite   : nouvelle version de la fiscalité d'un rachat d'assurance vie
// POST /test/simulateur-av/hypotheses  : nouvelle version des hypothèses et limites du simulateur
// Refus : {message} (400 valeur invalide, 409 date déjà prise).
@RestController
@RequestMapping("/test/simulateur-av")
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class SimulateurAvTestController {

	private final FiscaliteAssuranceVie fiscalite;
	private final ParametresSimulateurAv parametres;

	SimulateurAvTestController(FiscaliteAssuranceVie fiscalite, ParametresSimulateurAv parametres) {
		this.fiscalite = fiscalite;
		this.parametres = parametres;
	}

	public record Versions(List<FiscaliteAssuranceVie.Valeurs> fiscalite, List<ParametresSimulateurAv.Valeurs> simulateur) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Versions versions() {
		return new Versions(fiscalite.versions(), parametres.versions());
	}

	@PostMapping("/fiscalite")
	public FiscaliteAssuranceVie.Valeurs ajouterFiscalite(@RequestBody(required = false) FiscaliteAssuranceVie.Valeurs v) {
		return fiscalite.ajouter(v);
	}

	@PostMapping("/hypotheses")
	public ParametresSimulateurAv.Valeurs ajouterHypotheses(@RequestBody(required = false) ParametresSimulateurAv.Valeurs v) {
		return parametres.ajouter(v);
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

}
