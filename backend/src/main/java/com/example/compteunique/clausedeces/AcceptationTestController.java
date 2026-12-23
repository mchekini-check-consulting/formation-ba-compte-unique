package com.example.compteunique.clausedeces;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;

// CU-343 / CU-620 : outil de test « acceptation d'un bénéficiaire », par numéro de contrat, sans session : les
// bénéficiaires y sont désignés par leur rang et leur quote-part, jamais par leur nom.
// GET /test/clauses-deces?contrat= ; PUT /test/clauses-deces {numeroContrat, rang, accepte} : liste à jour.
// Absent en preprod et prod (ORDRES_SIMULES=false, helm.yaml : 404).
@RestController
@RequestMapping("/test/clauses-deces")
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class AcceptationTestController {

	private final AcceptationTest service;

	public AcceptationTestController(AcceptationTest service) {
		this.service = service;
	}

	/** rang : à partir de 1, dans l'ordre de la clause. */
	public record Ligne(int rang, BigDecimal quotePartPct, boolean accepte) {
	}

	public record Choix(String numeroContrat, Integer rang, Boolean accepte) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public List<Ligne> lire(@RequestParam("contrat") String contrat) {
		return lignes(service.lire(contrat));
	}

	@PutMapping
	public List<Ligne> choisir(@RequestBody Choix choix) {
		return lignes(service.choisir(choix.numeroContrat(), choix.rang(), Boolean.TRUE.equals(choix.accepte())));
	}

	private static List<Ligne> lignes(ClauseSignee clause) {
		var designes = clause.getBeneficiaires();
		return IntStream.range(0, designes.size()).mapToObj(i -> new Ligne(i + 1,
				designes.get(i).beneficiaire().quotePartPct(), designes.get(i).aAccepte())).toList();
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

}
