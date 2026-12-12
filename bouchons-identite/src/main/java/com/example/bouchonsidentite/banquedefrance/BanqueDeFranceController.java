package com.example.bouchonsidentite.banquedefrance;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.Consultation;
import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.LigneJournal;
import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.ReponseBanqueDeFrance;

// CU-373 : bouchon de la Banque de France (fichiers des incidents de paiement).
// POST /banque-de-france/consultations {demandeId, nom, prenoms, dateNaissance, casDeTest?}
//      -> {consultationId, resultat, simulee, message, consulteLe}
// GET  /banque-de-france/consultations?demandeId= -> journal de test (consultations simulées)
// Actif seulement si app.bouchon-banque-de-france.actif=true (local, dev, qualif ; false en preprod et prod,
// helm.yaml). Sinon ce contrôleur n'est pas créé : toute adresse reçoit 404.
// Via le gateway : https://gateway.<dépôt>.<env>.check-consulting.net/bouchons-identite/banque-de-france/...
@RestController
@RequestMapping("/banque-de-france")
@ConditionalOnProperty(name = "app.bouchon-banque-de-france.actif", havingValue = "true")
public class BanqueDeFranceController {

	private final BanqueDeFranceService service;

	public BanqueDeFranceController(BanqueDeFranceService service) {
		this.service = service;
	}

	@PostMapping("/consultations")
	public ReponseBanqueDeFrance consulter(@RequestBody(required = false) Consultation demande) {
		return service.consulter(demande);
	}

	@GetMapping("/consultations")
	public List<LigneJournal> journal(@RequestParam(required = false) String demandeId) {
		return service.journal(demandeId);
	}

}
