package com.example.compteunique.simulateurav;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.Demande;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.Hypotheses;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.Comparaison;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.SimulationRefusee;

// CU-548 (AV-18) / CU-549 (AV-19) : simulateur d'assurance vie, sans connexion (SessionObligatoire.ROUTES_PUBLIQUES).
// GET  /simulateur-av             : hypothèses, valeurs pré-remplies, limites, fiscalité et mentions
// POST /simulateur-av/simulations : saisie -> projection et capital net à la sortie ; rien n'est enregistré
// Refus : {message, champs} (400) ; 429 au-delà de la limite par adresse IP ; 409 tant que l'interrupteur
// « simulateur-av » est désactivé.
@RestController
@RequestMapping("/simulateur-av")
public class SimulateurAvController {

	static final String TROP_DE_DEMANDES = "Trop de simulations en peu de temps : réessayez dans une minute.";

	private final SimulateurAssuranceVie simulateur;
	private final LimiteDeDebit limite;

	SimulateurAvController(SimulateurAssuranceVie simulateur, LimiteDeDebit limite) {
		this.simulateur = simulateur;
		this.limite = limite;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public Hypotheses hypotheses() {
		return simulateur.hypotheses();
	}

	@PostMapping("/simulations")
	public ResponseEntity<Object> simuler(@RequestBody(required = false) Demande demande, HttpServletRequest requete) {
		if (!limite.autoriser(requete.getRemoteAddr(), System.currentTimeMillis())) {
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "60")
					.body(new Refus(TROP_DE_DEMANDES, Map.of()));
		}
		Comparaison resultat = simulateur.simuler(demande);
		return ResponseEntity.ok(resultat);
	}

	@ExceptionHandler(SimulationRefusee.class)
	public ResponseEntity<Refus> refusee(SimulationRefusee refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage(), refus.getChamps()));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), Map.of()));
	}

}
