package com.example.compteunique.livreta;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.livreta.LivretAController.Refus;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;

// CU-37 : « Mon Livret A » (session obligatoire).
// GET /livret-a/mon-livret : {numero, soldeCentimes, soldeMisAJourLe, ouvertLe, tauxPct, tauxDateEffet,
//     interetsAcquisCentimes, interetsDepuis, plafondCentimes, versableCentimes, plafondAtteint}.
// Sans Livret A : 404 {"message", "termine"} ; sans session : 401 (mêmes règles que LivretAController).
@RestController
@RequestMapping("/livret-a")
public class MonLivretAController {

	static final String SANS_LIVRET_A = "Vous n'avez pas encore de Livret A.";

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final MonLivretAService service;

	public MonLivretAController(MonLivretAService service) {
		this.service = service;
	}

	@GetMapping("/mon-livret")
	public MonLivretA monLivret(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return service.lire(jetonSession)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, SANS_LIVRET_A, true));
	}

	@ExceptionHandler({ DemandeRefusee.class, ClienteNonConnecteeException.class, CompteInaccessibleException.class })
	public ResponseEntity<Refus> refus(RuntimeException erreur) {
		return LivretAController.reponseDe(erreur);
	}

}
