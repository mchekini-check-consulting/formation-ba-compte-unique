package com.example.compteunique.livreta;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.livreta.LivretAController.Refus;
import com.example.compteunique.livreta.VirementLivretAService.Preparation;
import com.example.compteunique.livreta.VirementLivretAService.Virement;

// CU-41 (US-30) : virement exceptionnel du compte courant vers le Livret A (session obligatoire).
// GET  /livret-a/virements/preparation : {compteDebite, soldeDisponibleCentimes, versableCentimes, minimumCentimes,
//      plafondAtteint}
// POST /livret-a/virements : {"montant": "150,50"} -> virement en attente, code envoyé par SMS
// POST /livret-a/virements/{id}/code : nouveau code
// POST /livret-a/virements/{id}/confirmation : {"code": "123456"} -> virement effectué (récapitulatif)
// Refus : {"message", "termine"} (mêmes règles que LivretAController) ; 423 pendant le blocage de 30 minutes.
@RestController
@RequestMapping("/livret-a/virements")
public class VirementLivretAController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final VirementLivretAService service;

	public VirementLivretAController(VirementLivretAService service) {
		this.service = service;
	}

	/** Montant saisi par la cliente, en euros (« 150 » ou « 150,50 »). */
	public record Montant(String montant) {
	}

	/** Code reçu par SMS. */
	public record Code(String code) {
	}

	@GetMapping("/preparation")
	public Preparation preparer(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return service.preparer(jetonSession);
	}

	@PostMapping
	public Virement demander(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Montant montant) {
		return service.demander(jetonSession, montant == null ? null : montant.montant());
	}

	@PostMapping("/{id}/code")
	public Virement nouveauCode(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long id) {
		return service.nouveauCode(jetonSession, id);
	}

	@PostMapping("/{id}/confirmation")
	public Virement confirmer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long id, @RequestBody(required = false) Code code) {
		return service.confirmer(jetonSession, id, code == null ? null : code.code());
	}

	@ExceptionHandler({ DemandeRefusee.class, ClienteNonConnecteeException.class, CompteInaccessibleException.class })
	public ResponseEntity<Refus> refus(RuntimeException erreur) {
		return LivretAController.reponseDe(erreur);
	}

}
