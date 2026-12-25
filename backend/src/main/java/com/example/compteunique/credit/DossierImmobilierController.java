package com.example.compteunique.credit;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.credit.AssurancesEmprunteur.ChoixAutre;
import com.example.compteunique.credit.AssurancesEmprunteur.ChoixBanque;
import com.example.compteunique.credit.AssurancesEmprunteur.ConfirmationAssurance;
import com.example.compteunique.credit.AssurancesEmprunteur.EnsembleAssurance;
import com.example.compteunique.credit.DossiersImmobiliers.Accueil;
import com.example.compteunique.credit.DossiersImmobiliers.Confirmation;
import com.example.compteunique.credit.DossiersImmobiliers.Depart;
import com.example.compteunique.credit.DossiersImmobiliers.Ensemble;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieBien;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieCout;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieFinancement;
import com.example.compteunique.credit.DossiersImmobiliers.Vue;
import com.example.compteunique.credit.FicheAssurance.Fiche;
import com.example.compteunique.credit.PlansFinancement.Choix;
import com.example.compteunique.credit.PlansFinancement.EnsemblePlan;
import com.example.compteunique.credit.PlansFinancement.Validation;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCharges;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargnes;
import com.example.compteunique.credit.SituationsDeclarees.SaisieRevenus;
import com.example.compteunique.credit.SituationsDeclarees.VueSituation;

// CU-600 et CU-602 : dossier de prêt immobilier de la cliente connectée (session obligatoire). Montants et adresse du bien toujours
// dans le corps de la demande, jamais dans l'adresse.
// GET    /dossiers-credit-immo                   : dossiers en cours et date de la dernière simulation
// POST   /dossiers-credit-immo                   : {depuisSimulation, autreProjet} -> 201, dossier commencé
// GET    /dossiers-credit-immo/{id}              : dossier et étape à rouvrir
// PUT    /dossiers-credit-immo/{id}/projet, /cout, /financement : {version, ...} enregistre une étape -> dossier
// CU-602, situation de la cliente vue depuis ce dossier (versions du dossier et de la situation dans la demande) :
// GET    /dossiers-credit-immo/{id}/situation    : situation, comptes et crédits de la banque, taux d'effort
// PUT    /dossiers-credit-immo/{id}/situation/revenus, /charges, /epargne -> {dossier, situation}
// POST   /dossiers-credit-immo/{id}/confirmation : {version, versionSituation, exact} -> {dossier, situation}
// CU-605, plan de financement, ouvert après la première confirmation -> {dossier, plan} :
// GET    /dossiers-credit-immo/{id}/plan            : plan du jour, comparaison des durées, dernier plan validé
// PUT    /dossiers-credit-immo/{id}/plan            : {version, dureeAns, decalageMois, jourPrelevement}
// POST   /dossiers-credit-immo/{id}/plan/validation : {version, mensualite, coutTotal, taegPct} (montants affichés)
// CU-606, assurance, ouverte après la première validation du plan -> {dossier, assurance} :
// GET    /dossiers-credit-immo/{id}/assurance              : coûts, choix en cours et choix confirmé
// POST   /dossiers-credit-immo/{id}/assurance/fiche        : texte de la fiche ; la première ouverture est enregistrée
// POST   /dossiers-credit-immo/{id}/assurance/banque       : {version, parts, effacerContrat}
// POST   /dossiers-credit-immo/{id}/assurance/autre        : formulaire {version, nom, coutTotal, coutHuitAns, effacerContrat, fichier}
// POST   /dossiers-credit-immo/{id}/assurance/confirmation : {version, numero, mensualite, coutTotal, taegPct, effacerContrat}
// DELETE /dossiers-credit-immo/{id}              : 204
// Refus : {message, champs} : 400 saisie, 404 dossier inconnu ou d'une autre cliente, 412 version dépassée (autre onglet),
// 409 compte courant non ouvert, dossier déjà en cours, confirmation à refaire, taux absents ou changés (plan), ou interrupteur « demande-credit-immo » désactivé ; 401 sans session.
@RestController
@RequestMapping("/dossiers-credit-immo")
public class DossierImmobilierController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final DossiersImmobiliers dossiers;
	private final PlansFinancement plans;
	private final AssurancesEmprunteur assurances;
	private final BanqueCliente banque;

	public DossierImmobilierController(DossiersImmobiliers dossiers, PlansFinancement plans,
			AssurancesEmprunteur assurances, BanqueCliente banque) {
		this.dossiers = dossiers;
		this.plans = plans;
		this.assurances = assurances;
		this.banque = banque;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping
	public Accueil accueil(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return dossiers.accueil(jetonSession);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public Vue commencer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Depart depart) {
		return dossiers.commencer(jetonSession, depart);
	}

	@GetMapping("/{id}")
	public Vue consulter(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		return dossiers.consulter(jetonSession, id);
	}

	@PutMapping("/{id}/projet")
	public Vue decrire(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody(required = false) SaisieBien saisie) {
		return dossiers.decrire(jetonSession, id, saisie);
	}

	@PutMapping("/{id}/cout")
	public Vue chiffrer(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody(required = false) SaisieCout saisie) {
		return dossiers.chiffrer(jetonSession, id, saisie);
	}

	@PutMapping("/{id}/financement")
	public Vue financer(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody(required = false) SaisieFinancement saisie) {
		return dossiers.financer(jetonSession, id, saisie);
	}

	@GetMapping("/{id}/situation")
	public VueSituation situation(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		return dossiers.consulterSituation(jetonSession, id, banque.lire(jetonSession));
	}

	@PutMapping("/{id}/situation/revenus")
	public Ensemble declarerRevenus(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody SaisieRevenus saisie) {
		return dossiers.declarerRevenus(jetonSession, id, saisie, banque.lire(jetonSession));
	}

	@PutMapping("/{id}/situation/charges")
	public Ensemble declarerCharges(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody SaisieCharges saisie) {
		return dossiers.declarerCharges(jetonSession, id, saisie, banque.lire(jetonSession));
	}

	@PutMapping("/{id}/situation/epargne")
	public Ensemble declarerEpargne(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody SaisieEpargnes saisie) {
		return dossiers.declarerEpargne(jetonSession, id, saisie, banque.lire(jetonSession));
	}

	@PostMapping("/{id}/confirmation")
	public Ensemble confirmer(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody Confirmation saisie) {
		return dossiers.confirmer(jetonSession, id, saisie, banque.lire(jetonSession));
	}

	@GetMapping("/{id}/plan")
	public EnsemblePlan plan(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		return plans.consulter(jetonSession, id, banque.lire(jetonSession));
	}

	@PutMapping("/{id}/plan")
	public EnsemblePlan choisirPlan(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody Choix choix) {
		return plans.choisir(jetonSession, id, choix, banque.lire(jetonSession));
	}

	@PostMapping("/{id}/plan/validation")
	public EnsemblePlan validerPlan(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody Validation affiche) {
		return plans.valider(jetonSession, id, affiche, banque.lire(jetonSession));
	}

	@GetMapping("/{id}/assurance")
	public EnsembleAssurance assurance(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		return assurances.consulter(jetonSession, id);
	}

	@PostMapping("/{id}/assurance/fiche")
	public Fiche ouvrirLaFiche(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		return assurances.ouvrirLaFiche(jetonSession, id);
	}

	@PostMapping("/{id}/assurance/banque")
	public EnsembleAssurance choisirLaBanque(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long id, @RequestBody ChoixBanque choix) {
		return assurances.choisirLaBanque(jetonSession, id, choix);
	}

	@PostMapping("/{id}/assurance/autre")
	public EnsembleAssurance choisirUnAutreAssureur(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long id, @ModelAttribute ChoixAutre choix,
			@RequestParam(name = "fichier", required = false) List<MultipartFile> fichier) {
		return assurances.choisirUnAutreAssureur(jetonSession, id, choix, fichier);
	}

	@PostMapping("/{id}/assurance/confirmation")
	public EnsembleAssurance confirmerAssurance(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long id, @RequestBody ConfirmationAssurance affiche) {
		return assurances.confirmer(jetonSession, id, affiche);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void supprimer(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		dossiers.supprimer(jetonSession, id);
	}

	@ExceptionHandler(SimulationImmoRefusee.class)
	public ResponseEntity<Refus> saisieRefusee(SimulationImmoRefusee refus) {
		return ResponseEntity.badRequest().body(new Refus(refus.getMessage(), refus.getChamps()));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), Map.of()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(DossiersImmobiliers.COMPTE_REQUIS, Map.of()));
	}

}
