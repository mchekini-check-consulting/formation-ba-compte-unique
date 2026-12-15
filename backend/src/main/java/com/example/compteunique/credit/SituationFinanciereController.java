package com.example.compteunique.credit;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.credit.SituationFinanciereCliente.Etat;
import com.example.compteunique.credit.SituationFinanciereCliente.Saisie;
import com.example.compteunique.credit.SituationFinanciereCliente.SaisieRefusee;

// CU-363 : revenus, charges et crédits en cours de la cliente connectée (session obligatoire).
// GET /situation-financiere : dernière déclaration (montants, date, à jour ou non) ou montants vides
// PUT /situation-financiere : {revenusNets, loyerOuCreditImmobilier, creditsEnCours} -> déclaration enregistrée
// Refus : {message, champs} (400) ; 409 tant que l'interrupteur « simulateur-credit » est désactivé ; 401 sans session.
@RestController
@RequestMapping("/situation-financiere")
public class SituationFinanciereController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final SituationFinanciereCliente situation;

	public SituationFinanciereController(SituationFinanciereCliente situation) {
		this.situation = situation;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public Etat consulter(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return situation.consulter(jetonSession);
	}

	@PutMapping
	public Etat declarer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Saisie saisie) {
		return situation.declarer(jetonSession, saisie);
	}

	@ExceptionHandler(SaisieRefusee.class)
	public ResponseEntity<Refus> refusee(SaisieRefusee refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage(), refus.getChamps()));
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
