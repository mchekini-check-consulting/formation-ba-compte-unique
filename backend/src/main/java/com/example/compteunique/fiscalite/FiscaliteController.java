package com.example.compteunique.fiscalite;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.SaisieRefusee;
import com.example.compteunique.fiscalite.Fiscalite.Vue;

// PER-08 (CU-315) : page « Ma situation fiscale » de la cliente connectée (session obligatoire).
// GET  /situation-fiscale : situation en vigueur, historique daté, versements PER de l'année et estimation
// POST /situation-fiscale : {plafondEuros, anneePlafond, tmi} -> nouvelle situation ajoutée à l'historique
// Refus : {message, champs} ; 409 tant que l'interrupteur « situation-fiscale » est désactivé.
@RestController
@RequestMapping("/situation-fiscale")
public class FiscaliteController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final Fiscalite service;

	public FiscaliteController(Fiscalite service) {
		this.service = service;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public Vue situation(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return service.situation(jetonSession);
	}

	@PostMapping
	public Vue saisir(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Saisie saisie) {
		return service.saisir(jetonSession, saisie);
	}

	@ExceptionHandler(SaisieRefusee.class)
	public ResponseEntity<Refus> saisieRefusee(SaisieRefusee refus) {
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new Refus(refus.getMessage(), refus.getChamps()));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), Map.of()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus("Aucun compte courant", Map.of()));
	}

}
