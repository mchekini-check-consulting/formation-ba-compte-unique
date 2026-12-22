package com.example.compteunique.profil;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.profil.ProfilClientService.ProfilIncomplet;
import com.example.compteunique.profil.ProfilClientService.Statut;
import com.example.compteunique.profil.ProfilClientService.Validation;
import com.example.compteunique.profil.SituationFiscaleDuProfil.Affichee;

// CU-10 (US-05) : profil client de la cliente connectée (session obligatoire).
// GET  /profil           : {"statut", "profil"} ; profil = dernière version (null sans profil), pour pré-remplir.
// POST /profil           : {"reponses", "consentement", "situationFiscale"} -> nouvelle version (201), ou 400 {"message",
//                          "champs"}. CU-570 : situationFiscale = {"id"} de la situation affichée à l'écran (null si
//                          l'écran n'a pas pu la lire) ; 409 {"message"} si elle a changé depuis ; "information" de la
//                          réponse : message à afficher si la situation fiscale n'a pas suivi le profil.
// GET  /profil/versions  : toutes les versions, de la plus récente à la plus ancienne.
@RestController
@RequestMapping("/profil")
public class ProfilClientController {

	static final String MESSAGE_INCOMPLET = "Votre profil est à compléter : corrigez les réponses signalées. "
			+ "Aucune souscription de PER ni d'assurance vie n'est possible tant qu'il n'est pas validé.";

	static final String MESSAGE_SITUATION_NON_MISE_A_JOUR = "Votre situation fiscale n'a pas été mise à jour.";

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final ProfilClientService service;
	private final ValidationProfil validation;

	public ProfilClientController(ProfilClientService service, ValidationProfil validation) {
		this.service = service;
		this.validation = validation;
	}

	public record ProfilVue(int version, OffsetDateTime valideLe, OffsetDateTime revaliderLe, Reponses reponses,
			String profilInvestisseur, int scoreInvestisseur, String information) {

		static ProfilVue de(ProfilKyc p) {
			return de(p, null);
		}

		static ProfilVue de(ProfilKyc p, String information) {
			return new ProfilVue(p.getVersion(), p.getValideLe(), p.getRevaliderLe(), p.getReponses(),
					p.getProfilInvestisseur(), p.getScoreInvestisseur(), information);
		}

	}

	/** prenom : D8, null si absent. */
	public record EtatVue(Statut statut, ProfilVue profil, String prenom) {
	}

	public record Questionnaire(Reponses reponses, Boolean consentement, Affichee situationFiscale) {
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public EtatVue etat(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		ProfilClientService.Etat etat = service.etat(jetonSession);
		return new EtatVue(etat.statut(), etat.profil().map(ProfilVue::de).orElse(null),
				service.prenom(jetonSession).orElse(null));
	}

	@PostMapping
	public ResponseEntity<ProfilVue> valider(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Questionnaire questionnaire) {
		Questionnaire q = questionnaire != null ? questionnaire : new Questionnaire(null, null, null);
		Validation v = validation.valider(jetonSession, q.reponses(), q.consentement(), q.situationFiscale());
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(ProfilVue.de(v.profil(), v.situationAJour() ? null : MESSAGE_SITUATION_NON_MISE_A_JOUR));
	}

	@GetMapping("/versions")
	public List<ProfilVue> versions(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return service.versions(jetonSession).stream().map(ProfilVue::de).toList();
	}

	@ExceptionHandler(ProfilIncomplet.class)
	public ResponseEntity<Refus> incomplet(ProfilIncomplet refus) {
		return ResponseEntity.badRequest().body(new Refus(MESSAGE_INCOMPLET, refus.getChamps()));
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
