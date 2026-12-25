package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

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
import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.credit.OutilsAssurance.DemandeTest;

// CU-619 partie 2 : assureur simulé, par identifiant de cliente saisi. Absent en preprod et prod (« Outils de test »).
// GET  /test/assureur?identifiant=... : {reponse, nouveauTarif} ; PUT {identifiant, reponse, nouveauTarif}
// GET  /test/assurances-immobilier?identifiant=... : demandes en attente et contrats en étude
// POST /test/assurances-immobilier/{numero}/reponse {identifiant, reponse, nouveauTarif} -> même liste
// POST /test/assurances-immobilier/{numero}/contrat {identifiant, accepte, garanties, texte} -> même liste
@RestController
@RequestMapping("/test")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class OutilsAssuranceController {

	private final OutilsAssurance outils;

	public OutilsAssuranceController(OutilsAssurance outils) {
		this.outils = outils;
	}

	public record Scenario(Decision reponse, BigDecimal nouveauTarif) {

		static Scenario de(Reponse r) {
			return new Scenario(r.decision(), r.nouveauTarifPct());
		}

	}

	public record Choix(String identifiant, Decision reponse, BigDecimal nouveauTarif) {

		Reponse lire() {
			return new Reponse(reponse, nouveauTarif);
		}

	}

	public record Etude(String identifiant, boolean accepte, Set<GarantieAssurance> garanties, String texte) {
	}

	public record Refus(String message) {
	}

	@GetMapping("/assureur")
	public Scenario lire(@RequestParam("identifiant") String identifiant) {
		return Scenario.de(outils.lire(identifiant));
	}

	@PutMapping("/assureur")
	public Scenario choisir(@RequestBody Choix choix) {
		return Scenario.de(outils.choisir(choix.identifiant(), choix.lire()));
	}

	@GetMapping("/assurances-immobilier")
	public List<DemandeTest> lister(@RequestParam("identifiant") String identifiant) {
		return outils.lister(identifiant);
	}

	@PostMapping("/assurances-immobilier/{numero}/reponse")
	public List<DemandeTest> repondre(@PathVariable long numero, @RequestBody Choix choix) {
		return outils.repondre(choix.identifiant(), numero, choix.lire());
	}

	@PostMapping("/assurances-immobilier/{numero}/contrat")
	public List<DemandeTest> etudier(@PathVariable long numero, @RequestBody Etude etude) {
		return outils.etudier(etude.identifiant(), numero, etude.accepte(), etude.garanties(), etude.texte());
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
