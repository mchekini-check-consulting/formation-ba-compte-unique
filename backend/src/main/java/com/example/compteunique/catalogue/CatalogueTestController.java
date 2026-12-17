package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.catalogue.CatalogueService.ValeurLiquidative;
import com.example.compteunique.catalogue.ChargementCatalogue.DepotInvalide;
import com.example.compteunique.catalogue.ChargementCatalogue.JourNonOuvre;
import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.recette.JournalRecette;

// CU-381 (TECH-13) : page de test /test/catalogue (sans session, comme les autres /test/...). Le prototype n'a pas de
// dépôt fournisseur : la testeuse dépose le fichier du jour, lance le batch sans attendre l'heure et lit le journal.
// POST /test/catalogue/fichiers  : déposer {nomFichier: "catalogue_uc_2026-11-23.csv", contenu}.
// GET  /test/catalogue/fichiers  : les 20 derniers fichiers déposés (sans leur contenu).
// POST /test/catalogue/batch     : lancer le batch maintenant pour la date métier (refusé un samedi ou un dimanche).
// GET  /test/catalogue/journal   : les 20 dernières exécutions, avec les lignes rejetées.
// GET  /test/catalogue/supports/{isin}/valeurs-liquidatives : historique des VL d'un support (CU-383).
// DELETE /test/catalogue/supports  : vider le catalogue (supports et VL), avant de recharger un fichier (CU-383).
// GET|PUT /test/catalogue/simulation-supports : simuler la liste des supports indisponible {indisponible} (CU-417).
// GET|PUT /test/catalogue/simulation-batch : simuler un batch automatique bloqué {bloque} (TECH-18, contrôle de 3 h).
// Absent en preprod et prod (CATALOGUE_SIMULE=false, helm.yaml : 404) ; le batch automatique y tourne toujours.
@RestController
@RequestMapping("/test/catalogue")
@ConditionalOnProperty(name = "app.test.catalogue-simule", havingValue = "true")
public class CatalogueTestController {

	private static final String PAGE = "/test/catalogue";

	private final ChargementCatalogue chargement;
	private final CatalogueService catalogue;
	private final SimulationSupports simulation;
	private final SimulationBatch simulationBatch;
	private final JournalRecette journal;

	public CatalogueTestController(ChargementCatalogue chargement, CatalogueService catalogue,
			SimulationSupports simulation, SimulationBatch simulationBatch, JournalRecette journal) {
		this.chargement = chargement;
		this.catalogue = catalogue;
		this.simulation = simulation;
		this.simulationBatch = simulationBatch;
		this.journal = journal;
	}

	public record Depot(String nomFichier, String contenu) {
	}

	public record FichierVue(String nomFichier, LocalDate dateFichier, OffsetDateTime deposeLe) {

		static FichierVue de(FichierDepose f) {
			return new FichierVue(f.getNomFichier(), f.getDateFichier(), f.getDeposeLe());
		}

	}

	public record LigneRejeteeVue(int numeroLigne, String codeIsin, String motif) {
	}

	public record JournalVue(LocalDate dateMetier, String declenchement, String nomFichier, OffsetDateTime debut,
			OffsetDateTime fin, int ajoutes, int modifies, int retires, int rejetees, String statut, String message,
			String motif, List<LigneRejeteeVue> lignesRejetees) {

		static JournalVue de(JournalBatch j) {
			return new JournalVue(j.getDateMetier(), j.getDeclenchement().name(), j.getNomFichier(), j.getDebut(),
					j.getFin(), j.getAjoutes(), j.getModifies(), j.getRetires(), j.getRejetees(), j.getStatut().name(),
					j.getMessage(), j.getMotif(), j.getLignesRejetees().stream()
							.map(l -> new LigneRejeteeVue(l.getNumeroLigne(), l.getCodeIsin(), l.getMotif()))
							.toList());
		}

	}

	/** CU-417 : liste des supports simulée indisponible ou non. */
	public record Simulation(boolean indisponible) {
	}

	/** TECH-18 : batch automatique simulé bloqué ou non. */
	public record SimulationBatchVue(boolean bloque) {
	}

	public record Refus(String message) {
	}

	@PostMapping("/fichiers")
	@ResponseStatus(HttpStatus.CREATED)
	public FichierVue deposer(@RequestBody Depot depot) {
		FichierVue fichier = FichierVue.de(chargement.deposer(depot.nomFichier(), depot.contenu()));
		journal.enregistrer(PAGE, "Fichier du catalogue", null, "déposé : " + fichier.nomFichier());
		return fichier;
	}

	@GetMapping("/fichiers")
	public List<FichierVue> fichiers() {
		return chargement.fichiersDeposes().stream().map(FichierVue::de).toList();
	}

	@PostMapping("/batch")
	public JournalVue lancer() {
		JournalVue resultat = JournalVue.de(chargement.lancer(Declenchement.MANUEL));
		journal.enregistrer(PAGE, "Chargement du catalogue", null, resultat.statut() + " : " + resultat.ajoutes() + " ajoutés, "
				+ resultat.modifies() + " modifiés, " + resultat.retires() + " retirés, " + resultat.rejetees() + " rejetés");
		return resultat;
	}

	@GetMapping("/journal")
	public List<JournalVue> journal() {
		return chargement.journal().stream().map(JournalVue::de).toList();
	}

	/** CU-383 : historique des valeurs liquidatives d'un support ; 404 si le support n'est pas au catalogue. */
	@GetMapping("/supports/{codeIsin}/valeurs-liquidatives")
	public ResponseEntity<List<ValeurLiquidative>> historique(@PathVariable String codeIsin) {
		if (catalogue.support(codeIsin).isEmpty()) {
			return ResponseEntity.notFound().build();
		}
		return ResponseEntity.ok(catalogue.historiqueVl(codeIsin));
	}

	/** CU-383 / CU-412 : vider le catalogue (supports et valeurs liquidatives) avant de recharger un fichier. */
	@DeleteMapping("/supports")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void vider() {
		chargement.vider();
		journal.enregistrer(PAGE, "Catalogue", null, "vidé");
	}

	/** CU-417 : état de la simulation « liste des supports indisponible ». */
	@GetMapping("/simulation-supports")
	public Simulation simulationSupports() {
		return new Simulation(simulation.estIndisponible());
	}

	/** CU-417 : active ou désactive la simulation ; l'écran /supports affiche alors son message d'indisponibilité. */
	@PutMapping("/simulation-supports")
	public Simulation simulerSupports(@RequestBody Simulation demande) {
		journal.enregistrer(PAGE, "Liste des supports indisponible", simulation.estIndisponible(),
				demande.indisponible());
		simulation.indisponible(demande.indisponible());
		return simulationSupports();
	}

	/** TECH-18 : état de la simulation « batch catalogue bloqué ». */
	@GetMapping("/simulation-batch")
	public SimulationBatchVue simulationBatch() {
		return new SimulationBatchVue(simulationBatch.estBloque());
	}

	/**
	 * TECH-18 : bloque ou débloque le batch automatique (plus aucune tentative, les contrôles continuent), pour
	 * vérifier l'alerte « batch catalogue non lancé » de 3 h.
	 */
	@PutMapping("/simulation-batch")
	public SimulationBatchVue simulerBatch(@RequestBody SimulationBatchVue demande) {
		journal.enregistrer(PAGE, "Batch catalogue bloqué", simulationBatch.estBloque(), demande.bloque());
		simulationBatch.bloquer(demande.bloque());
		return simulationBatch();
	}

	@ExceptionHandler(DepotInvalide.class)
	public ResponseEntity<Refus> depotInvalide(DepotInvalide refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(JourNonOuvre.class)
	public ResponseEntity<Refus> jourNonOuvre(JourNonOuvre refus) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(refus.getMessage()));
	}

}
