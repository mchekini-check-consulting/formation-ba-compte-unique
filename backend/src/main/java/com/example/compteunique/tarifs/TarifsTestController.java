package com.example.compteunique.tarifs;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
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

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.tarifs.ParametresTarifaires.TauxInvalide;
import com.example.compteunique.tarifs.TauxContrat.Origine;
import com.example.compteunique.tarifs.TauxDuContrat.TauxNonEnregistres;

// CU-529 : routes de recette /test/tarifs, sans session.
// GET  /test/tarifs                   : taux des produits en vigueur [{produit, version, dateEffet, taux: [{type, tauxPct}]}]
// PUT  /test/tarifs/{produit}/{type}  : {tauxPct} -> nouvelle version, pour les nouvelles souscriptions (journalisé)
// POST /test/tarifs/valeurs-initiales : les taux des deux produits reprennent ceux de la version initiale
// GET  /test/tarifs/contrat?numero=   : taux enregistrés avec un contrat (404 sans taux)
// GET  /test/tarifs/reprises          : les 20 dernières reprises
// Absente en preprod et prod (ORDRES_SIMULES=false, helm.yaml : 404).
@RestController
@RequestMapping("/test/tarifs")
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class TarifsTestController {

	private final ParametresTarifaires produits;
	private final TauxDuContrat contrats;

	public TarifsTestController(ParametresTarifaires produits, TauxDuContrat contrats) {
		this.produits = produits;
		this.contrats = contrats;
	}

	/** Taux null : non renseigné. */
	public record Taux(TypeFrais type, BigDecimal tauxPct) {
	}

	public record Conditions(Produit produit, String version, LocalDate dateEffet, List<Taux> taux) {
	}

	public record TauxEnregistre(TypeFrais type, BigDecimal tauxPct, String version, LocalDate dateEffet,
			Origine origine) {
	}

	public record Reprise(OffsetDateTime executeeLe, int repris, int dejaRenseignes, String contrats) {
	}

	public record NouveauTaux(BigDecimal tauxPct) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public List<Conditions> conditions() {
		return Arrays.stream(Produit.values()).map(p -> conditions(produits.enVigueur(p))).toList();
	}

	@PutMapping("/{produit}/{type}")
	public Conditions modifier(@PathVariable("produit") Produit produit, @PathVariable("type") TypeFrais type,
			@RequestBody NouveauTaux nouveau) {
		return conditions(produits.modifier(produit, type, nouveau.tauxPct()));
	}

	@PostMapping("/valeurs-initiales")
	public List<Conditions> valeursInitiales() {
		return Arrays.stream(Produit.values()).map(p -> conditions(produits.revenirAuxTauxInitiaux(p))).toList();
	}

	@GetMapping("/contrat")
	public List<TauxEnregistre> contrat(@RequestParam("numero") String numero) {
		return contrats.lire(numero).stream().map(t -> new TauxEnregistre(t.getTypeFrais(), t.getTauxPct(),
				t.getVersion(), t.getDateEffet(), t.getOrigine())).toList();
	}

	@GetMapping("/reprises")
	public List<Reprise> reprises() {
		return contrats.reprises().stream().map(r -> new Reprise(DateMetier.heureDeParis(r.getExecuteeLe()),
				r.getRepris(), r.getDejaRenseignes(), r.getContrats())).toList();
	}

	@ExceptionHandler(TauxInvalide.class)
	public ResponseEntity<Refus> invalide(TauxInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(TauxNonEnregistres.class)
	public ResponseEntity<Refus> absent(TauxNonEnregistres refus) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(refus.getMessage()));
	}

	private static Conditions conditions(VersionTarifaire v) {
		return new Conditions(v.getProduit(), v.getVersion(), v.getDateEffet(),
				Arrays.stream(TypeFrais.values()).map(t -> new Taux(t, v.taux(t))).toList());
	}

}
