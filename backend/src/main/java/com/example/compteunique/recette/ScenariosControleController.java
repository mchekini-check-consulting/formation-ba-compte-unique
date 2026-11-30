package com.example.compteunique.recette;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;

// CU-494 : résultat du prochain contrôle gel des avoirs / PPE, par identifiant de cliente saisi (sans session, sans
// liste des clientes). Absent en preprod et prod (interrupteur « Outils de test »).
// GET /test/controle-ppe?identifiant=... : {resultat} ; PUT /test/controle-ppe {identifiant, resultat}.
@RestController
@RequestMapping("/test/controle-ppe")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class ScenariosControleController {

	private final ScenariosControle scenarios;
	private final CompteService comptes;

	public ScenariosControleController(ScenariosControle scenarios, CompteService comptes) {
		this.scenarios = scenarios;
		this.comptes = comptes;
	}

	public record Scenario(ResultatControleTest resultat) {
	}

	public record Choix(String identifiant, ResultatControleTest resultat) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Scenario lire(@RequestParam("identifiant") String identifiant) {
		return new Scenario(scenarios.lire(comptes.compteParIdentifiant(identifiant).getCustomerId())
				.orElse(ResultatControleTest.NORMAL));
	}

	@PutMapping
	public ResponseEntity<Object> choisir(@RequestBody(required = false) Choix choix) {
		if (choix == null || choix.resultat() == null) {
			return ResponseEntity.badRequest().body(new Refus("Choisissez un résultat."));
		}
		scenarios.choisir(comptes.compteParIdentifiant(choix.identifiant()).getCustomerId(), choix.resultat());
		return ResponseEntity.ok(new Scenario(choix.resultat()));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
