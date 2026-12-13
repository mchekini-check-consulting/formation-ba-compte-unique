package com.example.compteunique.recette;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.recette.PresenceTest.DossierEnAttente;

// Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence », rubrique « Ouverture de compte ».
// GET  /test/presence                     -> [{reference, commenceLe}] : dossiers bloqués à l'étape selfie
// POST /test/presence/{reference}/passer  -> 204 : selfie conforme enregistré par le bouchon, inscrit au journal
// Absent en preprod et prod (FONCTIONNALITE_OUTILS_TEST=false, helm.yaml) : toute adresse reçoit 404.
@RestController
@RequestMapping("/test/presence")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class PresenceTestController {

	static final String BOUCHON_SANS_REPONSE = "Le bouchon d'identification ne répond pas : réessayez plus tard.";

	private final PresenceTest presence;

	public PresenceTestController(PresenceTest presence) {
		this.presence = presence;
	}

	public record Refus(String message) {
	}

	@GetMapping
	public List<DossierEnAttente> enAttente() {
		return presence.enAttente();
	}

	@PostMapping("/{reference}/passer")
	public ResponseEntity<Void> passer(@PathVariable String reference) {
		presence.passer(reference);
		return ResponseEntity.noContent().build();
	}

	@ExceptionHandler(BouchonSelfie.SansReponse.class)
	public ResponseEntity<Refus> sansReponse() {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Refus(BOUCHON_SANS_REPONSE));
	}

}
