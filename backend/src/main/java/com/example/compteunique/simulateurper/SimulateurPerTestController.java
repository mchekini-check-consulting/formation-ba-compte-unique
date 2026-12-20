package com.example.compteunique.simulateurper;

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
import com.example.compteunique.fiscalite.FiscalitePer;

// CU-555 à CU-557 : paramètres datés du simulateur PER, section de /test/parametres (local, dev, qualif ; absente en
// preprod et prod : 404). Une version n'est jamais modifiée : on en ajoute une, datée.
// GET  /test/simulateur-per             : {fiscalite: [versions], simulateur: [versions]}, la plus récente d'abord
// POST /test/simulateur-per/fiscalite   : nouvelle version de la fiscalité du PER
// POST /test/simulateur-per/hypotheses  : nouvelle version des hypothèses et limites du simulateur PER
// Refus : {message} (400 valeur invalide, 409 date déjà prise).
@RestController
@RequestMapping("/test/simulateur-per")
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class SimulateurPerTestController {

	private final FiscalitePer fiscalite;
	private final ParametresSimulateurPer parametres;

	SimulateurPerTestController(FiscalitePer fiscalite, ParametresSimulateurPer parametres) {
		this.fiscalite = fiscalite;
		this.parametres = parametres;
	}

	public record Versions(List<FiscalitePer.Valeurs> fiscalite, List<ParametresSimulateurPer.Valeurs> simulateur) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Versions versions() {
		return new Versions(fiscalite.versions(), parametres.versions());
	}

	@PostMapping("/fiscalite")
	public FiscalitePer.Valeurs ajouterFiscalite(@RequestBody(required = false) FiscalitePer.Valeurs v) {
		return fiscalite.ajouter(v);
	}

	@PostMapping("/hypotheses")
	public ParametresSimulateurPer.Valeurs ajouterHypotheses(@RequestBody(required = false) ParametresSimulateurPer.Valeurs v) {
		return parametres.ajouter(v);
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

}
