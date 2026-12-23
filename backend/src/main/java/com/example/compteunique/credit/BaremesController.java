package com.example.compteunique.credit;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.credit.Baremes.Ligne;
import com.example.compteunique.credit.Baremes.ValeurDeTest;

// CU-584 : barèmes de crédit datés, section de la page /test/parametres (sans session).
// GET  /test/baremes-credit                      : historique, valeurs de test comprises
// POST /test/baremes-credit                      : {type, valeur, dateDebut, dateFin} ajoute une valeur de test (journal)
// POST /test/baremes-credit/valeurs-officielles  : retire les valeurs de test (journal)
// Refus : {message}. Absentes en preprod et prod (TAUX_USURE_MODIFIABLE=false, helm.yaml, et ProtectionFonctionsDeTest).
@RestController
@RequestMapping("/test/baremes-credit")
@ConditionalOnProperty(name = "app.test.taux-usure-modifiable", havingValue = "true")
public class BaremesController {

	private final Baremes baremes;

	public BaremesController(Baremes baremes) {
		this.baremes = baremes;
	}

	public record Refus(String message) {
	}

	@GetMapping
	public List<Ligne> historique() {
		return baremes.historique();
	}

	@PostMapping
	public Ligne ajouter(@RequestBody(required = false) ValeurDeTest saisie) {
		return baremes.ajouterValeurDeTest(saisie);
	}

	@PostMapping("/valeurs-officielles")
	public List<Ligne> revenirAuxValeursOfficielles() {
		return baremes.revenirAuxValeursOfficielles();
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

}
