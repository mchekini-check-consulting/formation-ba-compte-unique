package com.example.compteunique.arbitrage;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.arbitrage.Arbitrages.Demande;
import com.example.compteunique.arbitrage.Arbitrages.Preparation;
import com.example.compteunique.arbitrage.Arbitrages.Vue;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;

// AV-08 (CU-339) et PER-12 (CU-319) : arbitrage d'un contrat de la cliente connectée (session obligatoire).
// GET  /arbitrages/preparation?contrat= : étape « saisie » (supports de départ et d'arrivée, minimum, date, délai)
// POST /arbitrages/recapitulatif        : {id, numeroContrat, supportDepart, supportArrivee, montant, totalite}
//                                         -> récapitulatif, rien n'est enregistré
// POST /arbitrages                      : même corps -> ordre passé (confirmation)
// Refus : {message} ; 409 tant que l'interrupteur « arbitrage » est désactivé.
@RestController
@RequestMapping("/arbitrages")
public class ArbitragesController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final Arbitrages service;

	public ArbitragesController(Arbitrages service) {
		this.service = service;
	}

	public record Refus(String message) {
	}

	@GetMapping("/preparation")
	public Preparation preparer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestParam(name = "contrat", required = false) String contrat) {
		return service.preparer(jetonSession, contrat);
	}

	@PostMapping("/recapitulatif")
	public Vue recapituler(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return service.recapituler(jetonSession, demande);
	}

	@PostMapping
	public Vue demander(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return service.demander(jetonSession, demande);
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
