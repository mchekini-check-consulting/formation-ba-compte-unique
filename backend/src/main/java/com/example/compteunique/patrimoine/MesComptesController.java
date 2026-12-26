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
import com.example.compteunique.patrimoine.MesComptes.Vue;

// CU-709 : GET /mes-comptes, comptes et contrats de la cliente connectée (session obligatoire, lecture seule), même si
// FONCTIONNALITE_PATRIMOINE est désactivé. 401 sans session.
@RestController
@RequestMapping("/mes-comptes")
public class MesComptesController {

	private final MesComptes mesComptes;

	public MesComptesController(MesComptes mesComptes) {
		this.mesComptes = mesComptes;
	}

	@GetMapping
	public Vue lire(@CookieValue(name = ConnexionController.COOKIE_SESSION, required = false) String jetonSession) {
		return mesComptes.lire(jetonSession);
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

}
