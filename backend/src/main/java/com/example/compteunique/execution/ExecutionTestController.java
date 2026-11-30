package com.example.compteunique.execution;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.catalogue.ChargementCatalogue;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;
import com.example.compteunique.execution.BouchonSocieteDeGestion.Scenario;
import com.example.compteunique.recette.JournalRecette;

// CU-377 (TECH-09) : page de test /test/execution (sans session, comme les autres /test/...).
// GET  /test/execution            : les 10 dernières exécutions (ordres exécutés, rejetés, en cours, ordres nets), les
//                                   arbitrages en attente de décision et le scénario de la société de gestion.
// POST /test/execution/lancement  : publier « catalogue mis à jour » pour la date métier du jour (202).
// GET|PUT /test/execution/scenario : réponse simulée de la société de gestion {reponse, codeIsin}.
// Absente en preprod et prod (EXECUTION_SIMULEE=false, helm.yaml : 404).
@RestController
@RequestMapping("/test/execution")
@ConditionalOnProperty(name = "app.test.execution-simulee", havingValue = "true")
class ExecutionTestController {

	private static final String PAGE = "/test/execution";

	private final ExecutionDuJourRepository jours;
	private final OrdreNetRepository nets;
	private final ExecutionOrdreRepository executions;
	private final OrdreNonExecuteRepository nonExecutes;
	private final ArbitrageEnAttenteRepository enAttente;
	private final BouchonSocieteDeGestion bouchon;
	private final ChargementCatalogue catalogue;
	private final DateMetier dateMetier;
	private final JournalRecette journal;
	private final boolean active;

	@SuppressWarnings("java:S107")
	ExecutionTestController(ExecutionDuJourRepository jours, OrdreNetRepository nets,
			ExecutionOrdreRepository executions, OrdreNonExecuteRepository nonExecutes,
			ArbitrageEnAttenteRepository enAttente, BouchonSocieteDeGestion bouchon, ChargementCatalogue catalogue,
			DateMetier dateMetier, JournalRecette journal, @Value("${app.execution.active:true}") boolean active) {
		this.jours = jours;
		this.nets = nets;
		this.executions = executions;
		this.nonExecutes = nonExecutes;
		this.enAttente = enAttente;
		this.bouchon = bouchon;
		this.catalogue = catalogue;
		this.dateMetier = dateMetier;
		this.journal = journal;
		this.active = active;
	}

	record NetVue(String support, Sens sens, BigDecimal montant, String reponse, String motif) {
	}

	record ExecuteVue(UUID ordreId, String numeroContrat, String produit, String type, Sens sens, String support,
			BigDecimal nombreParts, BigDecimal valeurLiquidative, LocalDate dateVl, BigDecimal montant,
			LocalDate dateValeur) {
	}

	record NonExecuteVue(UUID ordreId, String numeroContrat, String type, String resultat, String motif) {
	}

	record JourVue(LocalDate dateMetier, OffsetDateTime debut, OffsetDateTime fin, int executes, int rejetes,
			int restesEnCours, List<NetVue> nets, List<ExecuteVue> ordres, List<NonExecuteVue> nonExecutes) {
	}

	record EnAttenteVue(UUID ordreId, String numeroContrat, String supportDepart, String supportArrivee,
			BigDecimal montant, String motif, String statut, OffsetDateTime depuis) {
	}

	record Etat(LocalDate dateMetier, boolean suspendue, boolean executeeAujourdhui, Scenario scenario, List<JourVue> jours,
			List<EnAttenteVue> enAttente) {
	}

	record ScenarioDemande(ReponseSimulee reponse, String codeIsin) {
	}

	record Refus(String message) {
	}

	@GetMapping
	Etat etat() {
		LocalDate jour = dateMetier.aujourdhui();
		return new Etat(jour, !active, jours.findByDateMetier(jour).isPresent(), bouchon.scenario(),
				jours.findTop10ByOrderByIdDesc().stream().map(this::vue).toList(),
				enAttente.findAllByOrderByDepuisDesc().stream()
						.map(a -> new EnAttenteVue(a.getOrdreId(), a.getNumeroContrat(), a.getSupportDepart(),
								a.getSupportArrivee(), a.getMontant(), a.getMotif(), a.getStatut(),
								DateMetier.heureDeParis(a.getDepuis())))
						.toList());
	}

	@PostMapping("/lancement")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void lancer() {
		if (!active) {
			throw new ChaineSuspendue();
		}
		catalogue.publierMisAJour();
		journal.enregistrer(PAGE, "Exécution des ordres du " + dateMetier.aujourdhui(), null, "lancée");
	}

	@GetMapping("/scenario")
	Scenario scenario() {
		return bouchon.scenario();
	}

	@PutMapping("/scenario")
	Scenario choisir(@RequestBody ScenarioDemande demande) {
		if (demande.reponse() == null || demande.codeIsin() != null && demande.codeIsin().strip().length() > 12) {
			throw new ScenarioInvalide();
		}
		Scenario avant = bouchon.scenario();
		bouchon.choisir(new Scenario(demande.reponse(), demande.codeIsin()));
		Scenario apres = bouchon.scenario();
		journal.enregistrer(PAGE, "Réponse de la société de gestion", avant, apres);
		return apres;
	}

	@ExceptionHandler(ScenarioInvalide.class)
	ResponseEntity<Refus> invalide(ScenarioInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(ChaineSuspendue.class)
	ResponseEntity<Refus> suspendue(ChaineSuspendue refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage()));
	}

	private JourVue vue(ExecutionDuJour j) {
		return new JourVue(j.getDateMetier(), DateMetier.heureDeParis(j.getDebut()),
				j.getFin() == null ? null : DateMetier.heureDeParis(j.getFin()), j.getExecutes(), j.getRejetes(),
				j.getRestesEnCours(),
				nets.findByExecutionIdOrderByCodeSupport(j.getId()).stream()
						.map(n -> new NetVue(n.getCodeSupport(), n.getSens(), n.getMontant(), n.getReponse().name(),
								n.getMotif()))
						.toList(),
				executions.findByExecutionIdOrderByNumeroContratAscCodeSupportAsc(j.getId()).stream()
						.map(e -> new ExecuteVue(e.getOrdreId(), e.getNumeroContrat(),
								e.getProduit() == null ? null : e.getProduit().name(), e.getTypeOrdre().name(),
								e.getSens(), e.getCodeSupport(), e.getNombreParts(), e.getValeurLiquidative(),
								e.getDateVl(), e.getMontant(), e.getDateValeur()))
						.toList(),
				nonExecutes.findByExecutionIdOrderById(j.getId()).stream()
						.map(n -> new NonExecuteVue(n.getOrdreId(), n.getNumeroContrat(), n.getTypeOrdre().name(),
								n.getResultat().name(), n.getMotif()))
						.toList());
	}

	/** Chaîne suspendue dans cet environnement (409). */
	static class ChaineSuspendue extends RuntimeException {

		private static final long serialVersionUID = 1L;

		ChaineSuspendue() {
			super("La chaîne est suspendue dans cet environnement (EXECUTION_ACTIVE).");
		}

	}

	/** Scénario sans réponse, ou code ISIN trop long (400). */
	static class ScenarioInvalide extends RuntimeException {

		private static final long serialVersionUID = 1L;

		ScenarioInvalide() {
			super("Choisissez une réponse de la société de gestion (code ISIN de 12 caractères au plus).");
		}

	}

}
