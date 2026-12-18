package com.example.compteunique.patrimoine;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.patrimoine.Patrimoine.PatrimoineInactif;
import com.example.compteunique.patrimoine.Patrimoine.Vue;

// CU-356, CU-358, CU-364 : GET /patrimoine, Mon patrimoine de la cliente connectée (session obligatoire, lecture seule).
// 401 sans session ; 404 si FONCTIONNALITE_PATRIMOINE est désactivé.
@RestController
@RequestMapping("/patrimoine")
public class PatrimoineController {

	private final Patrimoine patrimoine;

	public PatrimoineController(Patrimoine patrimoine) {
		this.patrimoine = patrimoine;
	}

	@GetMapping
	public Vue lire(@CookieValue(name = ConnexionController.COOKIE_SESSION, required = false) String jetonSession) {
		return patrimoine.lire(jetonSession);
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(PatrimoineInactif.class)
	public ResponseEntity<Void> inactif() {
		return ResponseEntity.notFound().build();
	}

}
