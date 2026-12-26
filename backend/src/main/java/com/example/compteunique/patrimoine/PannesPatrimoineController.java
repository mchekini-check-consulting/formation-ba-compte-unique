package com.example.compteunique.patrimoine;

import java.util.List;
import java.util.Set;
import java.util.UUID;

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

import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.gestion.ModeDeGestion;

// CU-354 (outil de recette) : sources de Mon patrimoine en panne, par identifiant de cliente saisi (sans session).
// Absent en preprod et prod (PANNES_SIMULEES dans helm.yaml).
// GET /test/panne-patrimoine?identifiant=... : {sources, contrats: [{produit, numeroContrat, enPanne}]} ;
// PUT /test/panne-patrimoine {identifiant, source, enPanne} ; PUT /test/panne-patrimoine/contrat (CU-709)
// {identifiant, numeroContrat, enPanne}, 404 si le contrat n'est pas à cette cliente.
@RestController
@RequestMapping("/test/panne-patrimoine")
@ConditionalOnProperty(name = "app.test.pannes-simulees", havingValue = "true")
public class PannesPatrimoineController {

	private final PannesPatrimoine pannes;
	private final CompteService comptes;
	private final ModeDeGestion gestion;

	public PannesPatrimoineController(PannesPatrimoine pannes, CompteService comptes, ModeDeGestion gestion) {
		this.gestion = gestion;
		this.pannes = pannes;
		this.comptes = comptes;
	}

	static final String CONTRAT_INCONNU = "Cette cliente n'a pas ce contrat.";

	public record Contrat(CatalogueService.Produit produit, String numeroContrat, boolean enPanne) {
	}

	public record Etat(Set<Categorie> sources, List<Contrat> contrats) {
	}

	public record ChoixContrat(String identifiant, String numeroContrat, Boolean enPanne) {
	}

	public record Choix(String identifiant, Categorie source, Boolean enPanne) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat lire(@RequestParam("identifiant") String identifiant) {
		return etat(comptes.compteParIdentifiant(identifiant).getCustomerId());
	}

	@PutMapping
	public ResponseEntity<Object> choisir(@RequestBody(required = false) Choix choix) {
		if (choix == null || choix.source() == null || choix.enPanne() == null) {
			return ResponseEntity.badRequest().body(new Refus("Choisissez une source et son état."));
		}
		var cliente = comptes.compteParIdentifiant(choix.identifiant()).getCustomerId();
		pannes.choisir(cliente, choix.source(), choix.enPanne());
		return ResponseEntity.ok(etat(cliente));
	}

	@PutMapping("/contrat")
	public ResponseEntity<Object> choisirContrat(@RequestBody(required = false) ChoixContrat choix) {
		if (choix == null || choix.numeroContrat() == null || choix.enPanne() == null) {
			return ResponseEntity.badRequest().body(new Refus("Choisissez un contrat et son état."));
		}
		UUID cliente = comptes.compteParIdentifiant(choix.identifiant()).getCustomerId();
		if (gestion.contratsDe(cliente).stream().noneMatch(c -> c.numeroContrat().equals(choix.numeroContrat()))) {
			return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CONTRAT_INCONNU));
		}
		pannes.choisirContrat(cliente, choix.numeroContrat(), choix.enPanne());
		return ResponseEntity.ok(etat(cliente));
	}

	private Etat etat(UUID cliente) {
		Set<String> enPanne = pannes.contrats(cliente);
		return new Etat(pannes.sources(cliente), gestion.contratsDe(cliente).stream()
				.map(c -> new Contrat(c.produit(), c.numeroContrat(), enPanne.contains(c.numeroContrat()))).toList());
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
