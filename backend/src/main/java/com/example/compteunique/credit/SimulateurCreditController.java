package com.example.compteunique.credit;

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
import com.example.compteunique.credit.SimulateurCredit.Conditions;
import com.example.compteunique.credit.SimulateurCredit.Demande;
import com.example.compteunique.credit.SimulateurCredit.Resultat;
import com.example.compteunique.credit.SimulateurCredit.SimulationRefusee;

// CU-355 : simulateur de crédit de la cliente connectée (session obligatoire).
// GET  /simulateur-credit             : hypothèses (taux, limites, seuil d'endettement, budget connu ou non)
// POST /simulateur-credit/simulations : {montant, dureeMois} -> simulation calculée et enregistrée
// Refus : {message, champs} (400 ; 422 si le TAEG dépasse le taux d'usure) ; 409 tant que l'interrupteur
// « simulateur-credit » est désactivé ; 401 sans session.
@RestController
@RequestMapping("/simulateur-credit")
public class SimulateurCreditController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final SimulateurCredit simulateur;

	public SimulateurCreditController(SimulateurCredit simulateur) {
		this.simulateur = simulateur;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public Conditions conditions(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return simulateur.conditions(jetonSession);
	}

	@PostMapping("/simulations")
	public Resultat simuler(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return simulateur.simuler(jetonSession, demande);
	}

	@ExceptionHandler(SimulationRefusee.class)
	public ResponseEntity<Refus> refusee(SimulationRefusee refus) {
		HttpStatus statut = refus.getChamps().isEmpty() ? HttpStatus.UNPROCESSABLE_CONTENT : HttpStatus.BAD_REQUEST;
		return ResponseEntity.status(statut).body(new Refus(refus.getMessage(), refus.getChamps()));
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
