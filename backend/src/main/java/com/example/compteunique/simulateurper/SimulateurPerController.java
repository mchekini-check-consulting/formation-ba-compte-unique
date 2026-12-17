package com.example.compteunique.simulateurper;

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
import com.example.compteunique.simulateurav.LimiteDeDebit;
import com.example.compteunique.simulateurper.SimulateurPer.Demande;
import com.example.compteunique.simulateurper.SimulateurPer.Hypotheses;
import com.example.compteunique.simulateurper.SimulateurPer.SimulationRefusee;

// CU-555 à CU-557 : simulateur PER, sans connexion (SessionObligatoire.ROUTES_PUBLIQUES).
// GET  /simulateur-per             : hypothèses, valeurs pré-remplies, grille de sécurisation, limites, fiscalité, mentions
// POST /simulateur-per/simulations : saisie -> projection, économie d'impôt, sortie et bilan ; rien n'est enregistré
// Refus : {message, champs} (400) ; 429 au-delà de la limite par adresse IP (la même que le simulateur d'assurance
// vie) ; 409 tant que l'interrupteur « simulateur-per » est désactivé.
@RestController
@RequestMapping("/simulateur-per")
public class SimulateurPerController {

	static final String TROP_DE_DEMANDES = "Trop de simulations en peu de temps : réessayez dans une minute.";

	private final SimulateurPer simulateur;
	private final LimiteDeDebit limite;

	SimulateurPerController(SimulateurPer simulateur, LimiteDeDebit limite) {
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
		return ResponseEntity.ok(simulateur.simuler(demande));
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
