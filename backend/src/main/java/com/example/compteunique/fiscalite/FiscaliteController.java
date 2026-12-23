package com.example.compteunique.fiscalite;

import java.util.List;
import java.util.Map;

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
import com.example.compteunique.fiscalite.BaremesImpot.Tranche;
import com.example.compteunique.fiscalite.Fiscalite.AnneeVersements;
import com.example.compteunique.fiscalite.Fiscalite.Import;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.SaisieRefusee;
import com.example.compteunique.fiscalite.Fiscalite.Vue;

// PER-08 (CU-315) : page « Ma situation fiscale » de la cliente connectée (session obligatoire).
// GET  /situation-fiscale : situation en vigueur, historique daté, versements PER de l'année et estimation
// POST /situation-fiscale : {plafondEuros, anneePlafond, tmi} -> nouvelle situation ajoutée à l'historique
// CU-545 (PER-26) : POST /situation-fiscale/avis : {plafondEuros, anneePlafond, tmi, methode} lus sur l'avis dans le
// navigateur et confirmés (aucun autre champ accepté) ; GET /situation-fiscale/bareme/{anneeRevenus} : tranches du barème
// (404 si l'année n'est pas dans le paramètre), pour calculer la TMI dans le navigateur.
// CU-572 : GET /situation-fiscale/versements/{annee} : versements PER d'une année proposée (404 et message sinon).
// Refus : {message, champs} ; 409 tant que l'interrupteur « situation-fiscale » est désactivé.
@RestController
@RequestMapping("/situation-fiscale")
public class FiscaliteController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final Fiscalite service;
	private final BaremesImpot baremes;

	public FiscaliteController(Fiscalite service, BaremesImpot baremes) {
		this.service = service;
		this.baremes = baremes;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public Vue situation(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return service.situation(jetonSession);
	}

	@GetMapping("/versements/{annee}")
	public AnneeVersements versements(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable int annee) {
		return service.versements(jetonSession, annee);
	}

	@PostMapping
	public Vue saisir(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Saisie saisie) {
		return service.saisir(jetonSession, saisie);
	}

	@PostMapping("/avis")
	public Vue importer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Map<String, Object> corps) {
		return service.importer(jetonSession, Import.depuis(corps));
	}

	@GetMapping("/bareme/{anneeRevenus}")
	public List<Tranche> bareme(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable int anneeRevenus) {
		service.verifierAcces(jetonSession);
		return baremes.tranches(anneeRevenus);
	}

	@ExceptionHandler(SaisieRefusee.class)
	public ResponseEntity<Refus> saisieRefusee(SaisieRefusee refus) {
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new Refus(refus.getMessage(), refus.getChamps()));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), Map.of()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus("Aucun compte courant", Map.of()));
	}

}
