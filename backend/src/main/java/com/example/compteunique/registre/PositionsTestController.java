package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.registre.CalculPositions.Position;
import com.example.compteunique.registre.Registre.Comparaison;
import com.example.compteunique.registre.Registre.CorrectionImpossible;
import com.example.compteunique.registre.Registre.MouvementIntrouvable;

// CU-378 (TECH-10) : page de test /test/positions (sans session, comme les autres /test/...).
// GET  /test/positions                              : contrats du registre et purges de test.
// GET  /test/positions/contrat?contrat=             : mouvements, positions, prix moyen, primes nettes, instantané.
// POST /test/positions/recalcul?contrat=            : recalcul depuis les mouvements, comparé à l'instantané.
// POST /test/positions/mouvements/{id}/correction   : annulation puis nouveau mouvement {quantite} (200 ; 404, 409).
// Absente en preprod et prod (REGISTRE_SIMULE=false, helm.yaml : 404).
@RestController
@RequestMapping("/test/positions")
@ConditionalOnProperty(name = "app.test.registre-simule", havingValue = "true")
class PositionsTestController {

	private final Registre registre;
	private final CatalogueService catalogue;
	private final JournalRecette journal;

	PositionsTestController(Registre registre, CatalogueService catalogue, JournalRecette journal) {
		this.journal = journal;
		this.registre = registre;
		this.catalogue = catalogue;
	}

	record PurgeVue(OffsetDateTime purgeLe, String contrats, int mouvements) {
	}

	record Accueil(List<String> contrats, List<PurgeVue> purges) {
	}

	record PositionVue(String support, BigDecimal nombreParts, BigDecimal prixMoyen, BigDecimal montantInvesti,
			BigDecimal valeurLiquidative, BigDecimal valorisation) {
	}

	record MouvementVue(UUID id, LocalDate dateValeur, String support, String type, String sens, BigDecimal nombreParts,
			BigDecimal valeurLiquidative, BigDecimal montant, UUID mouvementAnnule, boolean annule,
			UUID evenementOrigine, LocalDate dateMetier) {
	}

	record InstantaneVue(LocalDate dateMetier, OffsetDateTime calculeLe, List<PositionVue> positions) {
	}

	record ContratVue(String numeroContrat, List<PositionVue> positions, BigDecimal primesNettes,
			List<MouvementVue> mouvements, InstantaneVue instantane) {
	}

	record RecalculVue(LocalDate dateInstantane, boolean identique, boolean mouvementsDepuis, List<PositionVue> recalcul,
			List<PositionVue> instantane) {
	}

	record Correction(BigDecimal quantite) {
	}

	record Refus(String message) {
	}

	@GetMapping
	Accueil accueil() {
		return new Accueil(registre.contrats(), registre.purges().stream()
				.map(p -> new PurgeVue(DateMetier.heureDeParis(p.getPurgeLe()), p.getContrats(), p.getMouvements()))
				.toList());
	}

	@GetMapping("/contrat")
	ContratVue contrat(@RequestParam("contrat") String contrat) {
		String numero = contrat.strip();
		List<MouvementRegistre> mouvements = registre.mouvements(numero);
		Set<UUID> annules = mouvements.stream().map(MouvementRegistre::getMouvementAnnule).filter(id -> id != null)
				.collect(Collectors.toSet());
		InstantaneVue instantane = registre.dernierInstantane()
				.map(j -> new InstantaneVue(j.getDateMetier(), DateMetier.heureDeParis(j.getCalculeeLe()),
						vues(registre.instantane(j.getDateMetier(), numero))))
				.orElse(null);
		return new ContratVue(numero, vues(registre.positionsDetaillees(numero)), registre.primesNettes(numero),
				mouvements.stream()
						.map(m -> new MouvementVue(m.getIdentifiant(), m.getDateValeur(), m.getCodeSupport(),
								m.getType().name(), m.getSens().name(), m.getNombreParts(), m.getValeurLiquidative(),
								m.getMontant(), m.getMouvementAnnule(), annules.contains(m.getIdentifiant()),
								m.getEvenementOrigine(), m.getDateMetier()))
						.toList(),
				instantane);
	}

	@PostMapping("/recalcul")
	ResponseEntity<Object> recalculer(@RequestParam("contrat") String contrat) {
		Optional<Comparaison> comparaison = registre.comparer(contrat.strip());
		if (comparaison.isEmpty()) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus("Aucun instantané calculé pour le moment."));
		}
		Comparaison c = comparaison.get();
		return ResponseEntity.ok(new RecalculVue(c.dateInstantane(), c.identique(), c.mouvementsDepuis(),
				vues(c.recalcul()), vues(c.instantane())));
	}

	@PostMapping("/mouvements/{id}/correction")
	ContratVue corriger(@PathVariable("id") UUID id, @RequestBody Correction correction) {
		MouvementRegistre corrige = registre.corriger(id, correction.quantite());
		String numero = corrige.getNumeroContrat();
		String avant = registre.mouvements(numero).stream().filter(m -> m.getIdentifiant().equals(id)).findFirst()
				.map(PositionsTestController::quantite).orElse(null);
		journal.enregistrer("/test/positions", "Mouvement corrigé, " + numero + ", " + corrige.getCodeSupport(), avant,
				quantite(corrige));
		return contrat(numero);
	}

	private static String quantite(MouvementRegistre m) {
		return m.getNombreParts() == null ? m.getMontant().toPlainString() + " €"
				: m.getNombreParts().stripTrailingZeros().toPlainString() + " parts";
	}

	@ExceptionHandler(MouvementIntrouvable.class)
	ResponseEntity<Refus> introuvable(MouvementIntrouvable refus) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(CorrectionImpossible.class)
	ResponseEntity<Refus> impossible(CorrectionImpossible refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage()));
	}

	private List<PositionVue> vues(List<Position> positions) {
		return positions.stream().map(this::vue).toList();
	}

	/** Prix moyen et montants arrondis à l'affichage seulement. */
	private PositionVue vue(Position p) {
		BigDecimal investi = Arrondi.euros(p.montant());
		if (p.nombreParts() == null) {
			return new PositionVue(p.codeSupport(), null, null, investi, null, investi);
		}
		BigDecimal vl = catalogue.support(p.codeSupport()).map(SupportUc::valeurLiquidative).orElse(null);
		return new PositionVue(p.codeSupport(), p.nombreParts(), Arrondi.euros(p.prixMoyen()), investi, vl,
				vl == null ? null : Arrondi.euros(p.nombreParts().multiply(vl)));
	}

}
