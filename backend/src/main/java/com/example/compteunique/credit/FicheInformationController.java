package com.example.compteunique.credit;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.credit.FicheInformationCredit.Fiche;
import com.example.compteunique.credit.FicheInformationCredit.SimulationIntrouvable;

// CU-357 : fiche d'information d'une simulation de crédit de la cliente connectée (session obligatoire).
// POST /simulateur-credit/simulations/{id}/fiche     : ouvre la fiche (ouverture enregistrée) -> contenu et état
// POST /simulateur-credit/simulations/{id}/fiche/lue : coche « J'ai lu la fiche d'information » -> état
// Refus : {message} ; 404 simulation inconnue ou d'une autre cliente ; 409 fiche pas encore ouverte, ou interrupteur
// « simulateur-credit » désactivé ; 401 sans session.
@RestController
@RequestMapping("/simulateur-credit/simulations/{simulationId}/fiche")
public class FicheInformationController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final FicheInformationCredit fiches;

	public FicheInformationController(FicheInformationCredit fiches) {
		this.fiches = fiches;
	}

	public record Refus(String message) {
	}

	@PostMapping
	public Fiche ouvrir(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId) {
		return fiches.ouvrir(jetonSession, simulationId);
	}

	@PostMapping("/lue")
	public Fiche cocher(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId) {
		return fiches.cocher(jetonSession, simulationId);
	}

	@ExceptionHandler(SimulationIntrouvable.class)
	public ResponseEntity<Refus> introuvable(SimulationIntrouvable refus) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(refus.getMessage()));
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
