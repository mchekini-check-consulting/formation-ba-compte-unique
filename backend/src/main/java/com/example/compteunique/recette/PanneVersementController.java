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

// CU-543 scénario 3 : panne du prochain versement libre, par identifiant de cliente saisi (sans session). Absent en
// preprod et prod (PANNES_SIMULEES dans helm.yaml).
// GET /test/panne-versement?identifiant=... : {armee} ; PUT /test/panne-versement {identifiant, armee}.
@RestController
@RequestMapping("/test/panne-versement")
@ConditionalOnProperty(name = "app.test.pannes-simulees", havingValue = "true")
public class PanneVersementController {

	private final PanneVersement pannes;
	private final CompteService comptes;

	public PanneVersementController(PanneVersement pannes, CompteService comptes) {
		this.pannes = pannes;
		this.comptes = comptes;
	}

	public record Etat(boolean armee) {
	}

	public record Choix(String identifiant, Boolean armee) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat lire(@RequestParam("identifiant") String identifiant) {
		return new Etat(pannes.armee(comptes.compteParIdentifiant(identifiant).getCustomerId()));
	}

	@PutMapping
	public ResponseEntity<Object> choisir(@RequestBody(required = false) Choix choix) {
		if (choix == null || choix.armee() == null) {
			return ResponseEntity.badRequest().body(new Refus("Choisissez d'armer ou d'annuler la panne."));
		}
		var cliente = comptes.compteParIdentifiant(choix.identifiant()).getCustomerId();
		pannes.choisir(cliente, choix.armee());
		return ResponseEntity.ok(new Etat(pannes.armee(cliente)));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
