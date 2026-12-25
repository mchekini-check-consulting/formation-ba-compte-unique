package com.example.compteunique.credit;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.credit.DocumentImmobilier.Raison;
import com.example.compteunique.credit.OutilsDocuments.DossierTest;

// CU-619 : outils de test des justificatifs, par identifiant de cliente saisi. Absent en preprod et prod (« Outils de test »).
// GET  /test/antivirus?identifiant=... : {resultat} ; PUT {identifiant, resultat}
// GET  /test/documents-immobilier?identifiant=... : dossiers et documents déposés, sans nom de fichier
// POST /test/documents-immobilier/{document}/decision {identifiant, accepte, raison} -> même liste
@RestController
@RequestMapping("/test")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class OutilsDocumentsController {

	private final ScenariosAntivirus scenarios;
	private final OutilsDocuments outils;
	private final CompteService comptes;

	public OutilsDocumentsController(ScenariosAntivirus scenarios, OutilsDocuments outils, CompteService comptes) {
		this.scenarios = scenarios;
		this.outils = outils;
		this.comptes = comptes;
	}

	public record Scenario(Resultat resultat) {
	}

	public record Choix(String identifiant, Resultat resultat) {
	}

	public record Decision(String identifiant, boolean accepte, Raison raison) {
	}

	public record Refus(String message) {
	}

	@GetMapping("/antivirus")
	public Scenario lire(@RequestParam("identifiant") String identifiant) {
		return new Scenario(scenarios.lire(comptes.compteParIdentifiant(identifiant).getCustomerId()));
	}

	@PutMapping("/antivirus")
	public Scenario choisir(@RequestBody Choix choix) {
		if (choix.resultat() == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, "Choisissez un résultat.");
		}
		scenarios.choisir(comptes.compteParIdentifiant(choix.identifiant()).getCustomerId(), choix.resultat());
		return new Scenario(choix.resultat());
	}

	@GetMapping("/documents-immobilier")
	public List<DossierTest> documents(@RequestParam("identifiant") String identifiant) {
		return outils.lister(identifiant);
	}

	@PostMapping("/documents-immobilier/{document}/decision")
	public List<DossierTest> decider(@PathVariable long document, @RequestBody Decision decision) {
		return outils.decider(decision.identifiant(), document, decision.accepte(), decision.raison());
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
