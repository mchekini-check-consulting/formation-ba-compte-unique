package com.example.compteunique.credit;

import org.springframework.http.HttpStatus;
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
import com.example.compteunique.credit.DemandeCreditCliente.Demande;
import com.example.compteunique.credit.DemandeCreditCliente.DemandeImpossible;
import com.example.compteunique.credit.FicheInformationCredit.SimulationIntrouvable;

// CU-366 : demande de crédit depuis une simulation de la cliente connectée (session obligatoire).
// GET  /simulateur-credit/simulations/{id}/demande : 200 demande déjà faite, 204 demande possible (récapitulatif)
// POST /simulateur-credit/simulations/{id}/demande : {casDeTest?} enregistre la demande et la décide (CU-367) ; une
//      demande restée « Demandée » est redécidée, une demande décidée est renvoyée telle quelle -> demande
// POST /simulateur-credit/simulations/{id}/demande/explication : explication écrite d'un refus (« Mes documents »)
// POST .../demande/offre/code : code SMS pour signer l'offre (CU-369) ; .../demande/offre/signature {code} -> offre
//      acceptée ; refus 400 code faux, 410 code expiré, 423 signature bloquée 30 minutes, 409 offre expirée ou bloquée
// Refus : {message, lien} ; 409 compte courant clôturé, fiche non lue, situation financière à déclarer
// (lien « situation-financiere »), interrupteur « simulateur-credit » désactivé ; 404 simulation inconnue ou d'une
// autre cliente ; 401 sans session.
@RestController
@RequestMapping("/simulateur-credit/simulations/{simulationId}/demande")
public class DemandeCreditController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final DemandeCreditCliente demandes;
	private final SignatureOffrePret signatures;

	public DemandeCreditController(DemandeCreditCliente demandes, SignatureOffrePret signatures) {
		this.demandes = demandes;
		this.signatures = signatures;
	}

	public record Refus(String message, String lien) {
	}

	@GetMapping
	public ResponseEntity<Demande> preparer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId) {
		return demandes.preparer(jetonSession, simulationId).map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.noContent().build());
	}

	/** CU-367 : résultat simulé de la Banque de France choisi sur /test/scenarios (bouchon seulement). */
	public record Validation(String casDeTest) {
	}

	@PostMapping
	public Demande demander(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId, @RequestBody(required = false) Validation validation) {
		return demandes.demander(jetonSession, simulationId, validation == null ? null : validation.casDeTest());
	}

	@PostMapping("/explication")
	public Demande expliquer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId) {
		return demandes.expliquer(jetonSession, simulationId);
	}

	/** CU-369 : code saisi par la cliente. */
	public record CodeSignature(String code) {
	}

	@PostMapping("/offre/code")
	public OffresPret.Offre envoyerCode(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId) {
		return signatures.envoyerCode(jetonSession, simulationId);
	}

	@PostMapping("/offre/signature")
	public OffresPret.Offre signer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long simulationId, @RequestBody(required = false) CodeSignature code) {
		return signatures.signer(jetonSession, simulationId, code == null ? null : code.code());
	}

	@ExceptionHandler(DemandeImpossible.class)
	public ResponseEntity<Refus> impossible(DemandeImpossible refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage(), refus.getLien()));
	}

	@ExceptionHandler(SimulationIntrouvable.class)
	public ResponseEntity<Refus> introuvable(SimulationIntrouvable refus) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(refus.getMessage(), null));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), null));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new Refus(DemandeCreditCliente.COMPTE_FERME, null));
	}

}
