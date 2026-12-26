package com.example.compteunique.souscription;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.ModeDeGestion.ChoixRefuse;
import com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee;
import com.example.compteunique.souscription.GestionAvantSignature.DemandeGestion;
import com.example.compteunique.souscription.GestionRefusee.EtapeACorriger;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie;
import com.example.compteunique.simulateurper.SimulateurPer;
import com.example.compteunique.souscription.EstimationSimulation.Estimation;
import com.example.compteunique.souscription.SouscriptionService.DemandeVersement;
import com.example.compteunique.souscription.SouscriptionService.Etat;
import com.example.compteunique.souscription.SouscriptionService.VersionsVues;

// CU-312 (PER-04) et CU-330 (AV-01) : parcours de souscription de la cliente connectée (session obligatoire), produit
// « per » ou « av ». GET /souscriptions/{produit} : état ; POST /versement {montant, origineFonds, originePrecision,
// typeClause, beneficiaires} ; POST /gestion {mode, profil, repartition} : choix avant signature (CU-528) ; POST /code : envoi du code SMS ; POST /signature {souscriptionId, code, versionConditions, versionGestion} : contrat créé et premier
// versement placé, si les conditions (CU-539) et la répartition (CU-528) affichées sont toujours les mêmes.
// POST /abandon {souscriptionId} (CU-705) : souscription non signée abandonnée, rien n'est débité.
// Refus : {message, etape} ; etape : VERSEMENT, GESTION ou SUPPORTS, l'étape du tunnel à corriger, sinon vide.
@RestController
@RequestMapping("/souscriptions/{produit}")
public class SouscriptionController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;
	private static final Map<String, Produit> PRODUITS = Map.of("per", Produit.PER, "av", Produit.AV);

	private final SouscriptionService service;
	private final SouscriptionControlee controlee;
	private final EstimationSimulation simulation;

	public SouscriptionController(SouscriptionService service, SouscriptionControlee controlee,
			EstimationSimulation simulation) {
		this.service = service;
		this.controlee = controlee;
		this.simulation = simulation;
	}

	/** CU-539, CU-528 : versions des conditions et de la gestion affichées au récapitulatif. */
	public record DemandeSignature(Long souscriptionId, String code, String versionConditions, String versionGestion) {
	}

	/** CU-705 : souscription non signée à abandonner. */
	public record DemandeAbandon(Long souscriptionId) {
	}

	public record Refus(String message, EtapeACorriger etape) {
	}

	@GetMapping
	public Etat etat(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit) {
		return service.etat(jetonSession, produit(produit));
	}

	@PostMapping("/versement")
	public Etat versement(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit, @RequestBody(required = false) DemandeVersement demande) {
		return service.choisirVersement(jetonSession, produit(produit),
				demande != null ? demande : new DemandeVersement(null, null, null, null, null));
	}

	@PostMapping("/gestion")
	public Etat gestion(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit, @RequestBody(required = false) DemandeGestion demande) {
		return controlee.choisirGestion(jetonSession, produit(produit),
				demande != null ? demande : new DemandeGestion(null, null, null));
	}

	@PostMapping("/code")
	public Etat code(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit) {
		return controlee.envoyerCode(jetonSession, produit(produit));
	}

	@PostMapping("/signature")
	public Etat signature(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit, @RequestBody(required = false) DemandeSignature demande) {
		return service.signer(jetonSession, produit(produit), demande == null ? null : demande.souscriptionId(),
				demande == null ? null : demande.code(),
				demande == null ? new VersionsVues(null, null)
						: new VersionsVues(demande.versionConditions(), demande.versionGestion()));
	}

	@PostMapping("/abandon")
	public Etat abandon(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit, @RequestBody(required = false) DemandeAbandon demande) {
		return service.abandonner(jetonSession, produit(produit), demande == null ? null : demande.souscriptionId());
	}

	/** CU-708 : encadré « Votre simulation », capital recalculé avec nos frais ; rien n'est enregistré. */
	@PostMapping("/estimation")
	public Estimation estimation(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable("produit") String produit, @RequestBody(required = false) EstimationSimulation.Demande demande) {
		return simulation.estimer(jetonSession, produit(produit),
				demande != null ? demande : new EstimationSimulation.Demande(null, null, null, null, null, null, null));
	}

	private static Produit produit(String produit) {
		Produit connu = PRODUITS.get(produit);
		if (connu == null) {
			throw new DemandeRefusee(HttpStatus.NOT_FOUND, "Produit inconnu : per ou av attendu.");
		}
		return connu;
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(),
				refus instanceof GestionRefusee gestion ? gestion.getEtape() : null));
	}

	/**
	 * CU-349, CU-528 : refus du module Gestion qui n'auraient pas été traduits par la souscription : toujours leur
	 * message, jamais une erreur technique ; rien n'est débité ni créé.
	 */
	@ExceptionHandler({ SupportInadapte.class, ChoixRefuse.class, AllocationImpossible.class, RepartitionRefusee.class })
	public ResponseEntity<Refus> inadapte(RuntimeException refus) {
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(new Refus(refus.getMessage(), null));
	}

	/** Traité ici : sinon Spring écrirait la valeur illisible (une date de naissance de bénéficiaire) dans les logs. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Refus> illisible() {
		return ResponseEntity.badRequest()
				.body(new Refus("Demande illisible : vérifiez les montants et les dates saisis.", null));
	}

	/** CU-708 : versements ou durée hors des limites du simulateur ; l'encadré s'affiche alors sans capital. */
	@ExceptionHandler({ SimulateurAssuranceVie.SimulationRefusee.class, SimulateurPer.SimulationRefusee.class })
	public ResponseEntity<Refus> simulationRefusee(RuntimeException refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage(), null));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus("Aucun compte courant", null));
	}

}
