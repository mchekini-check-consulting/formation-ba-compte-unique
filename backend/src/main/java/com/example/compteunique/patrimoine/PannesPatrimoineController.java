package com.example.compteunique.patrimoine;

import java.util.Set;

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

// CU-354 (outil de recette) : sources de Mon patrimoine en panne, par identifiant de cliente saisi (sans session).
// Absent en preprod et prod (PANNES_SIMULEES dans helm.yaml).
// GET /test/panne-patrimoine?identifiant=... : {sources} ; PUT /test/panne-patrimoine {identifiant, source, enPanne}.
@RestController
@RequestMapping("/test/panne-patrimoine")
@ConditionalOnProperty(name = "app.test.pannes-simulees", havingValue = "true")
public class PannesPatrimoineController {

	private final PannesPatrimoine pannes;
	private final CompteService comptes;

	public PannesPatrimoineController(PannesPatrimoine pannes, CompteService comptes) {
		this.pannes = pannes;
		this.comptes = comptes;
	}

	public record Etat(Set<Categorie> sources) {
	}

	public record Choix(String identifiant, Categorie source, Boolean enPanne) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat lire(@RequestParam("identifiant") String identifiant) {
		return new Etat(pannes.sources(comptes.compteParIdentifiant(identifiant).getCustomerId()));
	}

	@PutMapping
	public ResponseEntity<Object> choisir(@RequestBody(required = false) Choix choix) {
		if (choix == null || choix.source() == null || choix.enPanne() == null) {
			return ResponseEntity.badRequest().body(new Refus("Choisissez une source et son état."));
		}
		var cliente = comptes.compteParIdentifiant(choix.identifiant()).getCustomerId();
		pannes.choisir(cliente, choix.source(), choix.enPanne());
		return ResponseEntity.ok(new Etat(pannes.sources(cliente)));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
