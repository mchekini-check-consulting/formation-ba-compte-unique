package com.example.compteunique.catalogue;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;

// CU-491 : page /test/adequation (sans session). GET /test/adequation?identifiant=... : les 50 derniers rapports
// d'adéquation de la cliente, tels qu'enregistrés, avec le nom et le niveau de risque actuels de chaque support.
// Absente en preprod et prod (interrupteur « Outils de test »).
@RestController
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class AdequationTestController {

	private final RapportAdequationRepository rapports;
	private final CompteService comptes;
	private final CatalogueService catalogue;

	AdequationTestController(RapportAdequationRepository rapports, CompteService comptes, CatalogueService catalogue) {
		this.rapports = rapports;
		this.comptes = comptes;
		this.catalogue = catalogue;
	}

	/** Nom et niveau vides : support qui n'est plus au catalogue. */
	public record Support(String codeIsin, String nom, Integer niveauRisque) {
	}

	public record Rapport(OffsetDateTime proposeLe, Produit produit, String profil, int nombre, Integer niveauMaximum,
			List<Support> supports) {
	}

	public record Refus(String message) {
	}

	@GetMapping("/test/adequation")
	public List<Rapport> rapports(@RequestParam("identifiant") String identifiant) {
		return rapports.findTop50ByCustomerIdOrderByIdDesc(comptes.compteParIdentifiant(identifiant).getCustomerId())
				.stream().map(this::rapport).toList();
	}

	private Rapport rapport(RapportAdequation r) {
		List<Support> supports = Arrays.stream(r.getSupports().split("\\|")).filter(isin -> !isin.isBlank())
				.map(this::support).toList();
		return new Rapport(DateMetier.heureDeParis(r.getProposeLe()), r.getProduit(), r.getProfil(),
				supports.size(),
				supports.stream().map(Support::niveauRisque).filter(Objects::nonNull).max(Integer::compare).orElse(null),
				supports);
	}

	private Support support(String isin) {
		return catalogue.support(isin).map(s -> new Support(isin, s.nom(), s.niveauRisque()))
				.orElseGet(() -> new Support(isin, null, null));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
