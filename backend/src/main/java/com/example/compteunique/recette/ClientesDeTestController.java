package com.example.compteunique.recette;

import java.time.LocalDate;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.connexion.MotDePasseNonConformeException;
import com.example.compteunique.recette.ClientesDeTest.ClienteDeTest;
import com.example.compteunique.recette.ClientesDeTest.NaissanceRefusee;
import com.example.compteunique.recette.ClientesDeTest.ProfilInconnu;

// Outil « Créer une cliente de test » (PO, 30/11/2026), sans session. Absent en preprod et prod (« Outils de test »).
// POST /test/clientes {profil, motDePasse, confirmation, dateNaissance (facultative)} : {identifiant, profil, soldeCentimes} (201) ; 400 {message}.
@RestController
@RequestMapping("/test/clientes")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class ClientesDeTestController {

	private final ClientesDeTest service;

	public ClientesDeTestController(ClientesDeTest service) {
		this.service = service;
	}

	public record Demande(String profil, String motDePasse, String confirmation, LocalDate dateNaissance) {

		// Le mot de passe et la date de naissance ne doivent jamais apparaître dans un log.
		@Override
		public String toString() {
			return "Demande[profil=" + profil + "]";
		}

	}

	public record Refus(String message) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ClienteDeTest creer(@RequestBody Demande demande) {
		return service.creer(demande.profil(), demande.motDePasse(), demande.confirmation(), demande.dateNaissance());
	}

	@ExceptionHandler({ ProfilInconnu.class, NaissanceRefusee.class })
	public ResponseEntity<Refus> saisie(RuntimeException refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(MotDePasseNonConformeException.class)
	public ResponseEntity<Refus> motDePasse(MotDePasseNonConformeException refus) {
		return ResponseEntity.badRequest().body(new Refus(String.join(". ", refus.getRegles()) + "."));
	}

}
