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

// CU-34 : signature de la convention du Livret A (session obligatoire pour signer).
// GET  /livret-a/convention                          : {"version", "texte"} convention présentée à la signature.
// POST /livret-a/demandes/{reference}/code           : code de signature envoyé par SMS -> demande.
// POST /livret-a/demandes/{reference}/signature      : {"code": "123456"} -> demande signée, Livret A ouvert.
// Refus : {"message", "termine"} avec le message affiché à la cliente (mêmes règles que LivretAController).
@RestController
@RequestMapping("/livret-a")
public class SignatureLivretAController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final SignatureLivretAService signatures;
	private final LivretAService demandes;

	public SignatureLivretAController(SignatureLivretAService signatures, LivretAService demandes) {
		this.signatures = signatures;
		this.demandes = demandes;
	}

	/** Convention du Livret A : version et texte. */
	public record ConventionVue(String version, String texte) {
	}

	/** Code à 6 chiffres reçu par SMS. */
	public record CodeSignature(String code) {
	}

	@GetMapping("/convention")
	public ConventionVue convention() {
		return new ConventionVue(ConventionLivretA.VERSION, ConventionLivretA.TEXTE);
	}

	@PostMapping("/demandes/{reference}/code")
	public DemandeLivretAVue envoyerCode(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable String reference) {
		return DemandeLivretAVue.de(demandes.suivi(signatures.envoyerCode(jetonSession, reference)));
	}

	@PostMapping("/demandes/{reference}/signature")
	public DemandeLivretAVue signer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable String reference, @RequestBody(required = false) CodeSignature code) {
		return DemandeLivretAVue
				.de(demandes.suivi(signatures.signer(jetonSession, reference, code == null ? null : code.code())));
	}

	/** Sans session : 401 sans corps ; sans compte courant : 404 ; refus : son code et son message. */
	@ExceptionHandler({ DemandeRefusee.class, ClienteNonConnecteeException.class, CompteInaccessibleException.class })
	public ResponseEntity<Refus> refus(RuntimeException erreur) {
		return LivretAController.reponseDe(erreur);
	}

}
