package com.example.compteunique.versement;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.ModeDeGestion.ProfilNonValide;
import com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee;
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.Preparation;
import com.example.compteunique.versement.VersementsLibres.Vue;

// AV-03 (CU-332) et PER-05 (CU-350) : versement libre sur un contrat de la cliente connectée (session obligatoire).
// GET  /versements-libres?contrat=       : étape « montant » (contrat, compte débité, minimum, mentions)
// POST /versements-libres                : {id, numeroContrat, montant} -> récapitulatif (rien n'est débité)
// GET  /versements-libres/{id}           : récapitulatif ou confirmation
// POST /versements-libres/{id}/code      : envoi du code SMS
// POST /versements-libres/{id}/signature : {code} -> compte courant débité et ordres passés (confirmation)
// Refus : {message} ; 409 tant que l'interrupteur « versement-libre » est désactivé.
@RestController
@RequestMapping("/versements-libres")
public class VersementsLibresController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final VersementsLibres service;

	public VersementsLibresController(VersementsLibres service) {
		this.service = service;
	}

	public record DemandeSignature(String code) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Preparation preparer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestParam(name = "contrat", required = false) String contrat) {
		return service.preparer(jetonSession, contrat);
	}

	@PostMapping
	public Vue saisir(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return service.saisir(jetonSession, demande);
	}

	@GetMapping("/{id}")
	public Vue consulter(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable UUID id) {
		return service.consulter(jetonSession, id);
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
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

	/** GL-01 (CU-525) : répartition refusée (total, minimum, support retiré). */
	@ExceptionHandler(RepartitionRefusee.class)
	public ResponseEntity<Refus> repartition(RepartitionRefusee refus) {
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(ProfilNonValide.class)
	public ResponseEntity<Refus> profil(ProfilNonValide refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler({ SupportInadapte.class, AllocationImpossible.class })
	public ResponseEntity<Refus> inadapte(RuntimeException refus) {
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(new Refus(refus.getMessage()));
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
