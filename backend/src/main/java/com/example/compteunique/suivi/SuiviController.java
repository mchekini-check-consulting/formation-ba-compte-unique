package com.example.compteunique.suivi;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.suivi.SuiviEpargne.ContratRefuse;
import com.example.compteunique.suivi.SuiviEpargne.Detail;
import com.example.compteunique.suivi.SuiviEpargne.Valorisation;

// AV-09 (CU-334) et PER-10 (CU-317) : suivi de l'épargne, session obligatoire, lecture seule.
// GET /suivi/contrats            : valeur de chaque contrat de la cliente connectée (lignes de l'espace).
// GET /suivi/contrats/{numero}   : détail d'un contrat de la cliente connectée ; 403 pour un contrat inconnu ou d'une
//                                  autre cliente (même réponse) ; 401 sans session.
@RestController
@RequestMapping("/suivi")
public class SuiviController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final SuiviEpargne suivi;

	public SuiviController(SuiviEpargne suivi) {
		this.suivi = suivi;
	}

	public record Refus(String message) {
	}

	@GetMapping("/contrats")
	public List<Valorisation> contrats(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return suivi.valorisations(jetonSession);
	}

	@GetMapping("/contrats/{numero}")
	public Detail detail(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("numero") String numero) {
		return suivi.detail(jetonSession, numero);
	}

	@ExceptionHandler(ContratRefuse.class)
	public ResponseEntity<Refus> refuse(ContratRefuse refus) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Refus(refus.getMessage()));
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
