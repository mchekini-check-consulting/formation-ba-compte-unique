package com.example.bouchonsidentite.selfie;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.example.bouchonsidentite.selfie.VerificationSelfieRepository.PresenceEnAttente;

// Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence ».
// GET /stripe-identity/verifications-selfie/{dossierId}/dernier -> {resultat} (null tant qu'il n'y en a pas) : lu par
//     l'écran de la cliente pour passer seul à l'étape suivante.
// GET /stripe-identity/recette/presences-en-attente -> [{dossierId, pieceVerifieeLe}] : lu par le serveur principal.
// Le selfie conforme lui-même est enregistré par la route existante (POST .../verifications-selfie, SELFIE_CONFORME).
// Actif seulement si app.bouchon-recette.actif=true (local, dev, qualif ; false en preprod et prod, helm.yaml) ; sinon
// ces routes n'existent pas (404).
@RestController
@ConditionalOnProperty(name = "app.bouchon-recette.actif", havingValue = "true")
public class RecetteSelfieController {

	private final RecetteSelfieService service;

	public RecetteSelfieController(RecetteSelfieService service) {
		this.service = service;
	}

	public record DernierSelfie(ResultatSelfie resultat) {
	}

	@GetMapping("/stripe-identity/verifications-selfie/{dossierId}/dernier")
	public DernierSelfie dernier(@PathVariable String dossierId) {
		return new DernierSelfie(service.dernier(dossierId));
	}

	@GetMapping("/stripe-identity/recette/presences-en-attente")
	public List<PresenceEnAttente> enAttente() {
		return service.enAttente();
	}

}
