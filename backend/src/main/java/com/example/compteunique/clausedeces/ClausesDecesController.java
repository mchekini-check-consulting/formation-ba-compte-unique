package com.example.compteunique.clausedeces;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.clausedeces.ClausesDeces.Consultation;
import com.example.compteunique.clausedeces.ClausesDeces.Demande;
import com.example.compteunique.clausedeces.ClausesDeces.Vue;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;

// CU-343 / CU-620 : bénéficiaires en cas de décès d'un contrat de la cliente connectée (session obligatoire).
// GET  /clauses-deces?contrat=         : clause en vigueur et historique
// POST /clauses-deces                  : {id, numeroContrat, versionVue, type, beneficiaires} -> récapitulatif
// POST /clauses-deces/{id}/code        : envoi du code SMS
// POST /clauses-deces/{id}/signature   : {code} -> nouvelle clause en vigueur
// Refus : {message, termine} ; termine : la clause à jour est à réafficher ; 409 si l'interrupteur est désactivé.
@RestController
@RequestMapping("/clauses-deces")
public class ClausesDecesController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final ClausesDeces service;

	public ClausesDecesController(ClausesDeces service) {
		this.service = service;
	}

	public record DemandeSignature(String code) {
	}

	public record Refus(String message, boolean termine) {
	}

	@GetMapping
	public Consultation consulter(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestParam(name = "contrat", required = false) String contrat) {
		return service.consulter(jetonSession, contrat);
	}

	@PostMapping
	public Vue saisir(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return service.saisir(jetonSession, demande);
	}

	@PostMapping("/{id}/code")
	public Vue code(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable UUID id) {
		return service.envoyerCode(jetonSession, id);
	}

	@PostMapping("/{id}/signature")
	public Vue signature(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable UUID id,
			@RequestBody(required = false) DemandeSignature demande) {
		return service.signer(jetonSession, id, demande == null ? null : demande.code());
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), refus.isTermine()));
	}

	/** Traité ici : sinon Spring écrirait la valeur illisible (une date de naissance) dans les logs. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Refus> illisible() {
		return ResponseEntity.badRequest().body(new Refus(Clause.BENEFICIAIRE_INCOMPLET, false));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus("Aucun compte courant", false));
	}

}
