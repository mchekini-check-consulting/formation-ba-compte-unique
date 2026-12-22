package com.example.compteunique.rachat;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.rachat.Rachats.Demande;
import com.example.compteunique.rachat.Rachats.Preparation;
import com.example.compteunique.rachat.Rachats.Vue;

// AV-11 (CU-340) : rachat partiel d'une assurance vie de la cliente connectée (session obligatoire).
// GET  /rachats/preparation?contrat= : étape « saisie » (disponible, supports en gestion libre, option fiscale)
// POST /rachats                      : {id, numeroContrat, montant, support, option} -> récapitulatif, aucun ordre
// POST /rachats/{id}/code            : contrôle de conformité, puis envoi du code SMS
// POST /rachats/{id}/signature       : {code} -> ordres passés (confirmation)
// Refus : {message} ; 409 tant que l'interrupteur « rachat » est désactivé.
@RestController
@RequestMapping("/rachats")
public class RachatsController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final Rachats service;
	private final RachatsControles controles;

	public RachatsController(Rachats service, RachatsControles controles) {
		this.service = service;
		this.controles = controles;
	}

	public record DemandeSignature(String code) {
	}

	public record Refus(String message) {
	}

	@GetMapping("/preparation")
	public Preparation preparer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestParam(name = "contrat", required = false) String contrat) {
		return service.preparer(jetonSession, contrat);
	}

	@PostMapping
	public Vue saisir(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return service.saisir(jetonSession, demande);
	}

	@PostMapping("/{id}/code")
	public Vue code(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable UUID id) {
		return controles.envoyerCode(jetonSession, id);
	}

	@PostMapping("/{id}/signature")
	public Vue signature(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable UUID id,
			@RequestBody(required = false) DemandeSignature demande) {
		return service.signer(jetonSession, id, demande == null ? null : demande.code());
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus("Aucun compte courant"));
	}

}
