package com.example.compteunique.credit;

import java.util.Map;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.credit.Baremes.BaremeIndisponible;
import com.example.compteunique.credit.FraisNotaire.Achat;
import com.example.compteunique.credit.SimulateurImmobilier.Demande;
import com.example.compteunique.credit.SimulateurImmobilier.Hypotheses;
import com.example.compteunique.credit.SimulateurImmobilier.Resultat;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.simulateurav.LimiteDeDebit;

import jakarta.servlet.http.HttpServletRequest;

// CU-589 : simulateur de prêt immobilier. Montants toujours dans le corps de la demande, jamais dans l'adresse.
// GET  /simulateur-credit-immo                 : hypothèses (visiteuse, sans session : SessionObligatoire)
// POST /simulateur-credit-immo/simulations     : calcul, rien n'est enregistré ; 429 au-delà de la limite par adresse IP
// POST /simulateur-credit-immo/frais-notaire   : CU-590, estimation des frais de notaire, visiteuse et cliente, même
//                                                limite ; 422 si aucun taux n'est en vigueur (la cliente saisit le montant)
// GET  /decouverte-credit-immo                 : CU-599, page « Découvrir le prêt immobilier », visiteuse et cliente
// GET  /fiche-assurance-emprunteur             : CU-606, texte de la fiche sur l'assurance ; rien n'est enregistré
// GET  /mon-simulateur-credit-immo             : hypothèses et déclaration de la cliente connectée (401 sans session)
// POST /mon-simulateur-credit-immo/simulations : calcul enregistré pour la cliente connectée (401 sans session)
// Refus : {message, champs} : 400 saisie, 422 prêt non proposé, 503 barème absent ou périmé, 409 tant que
// l'interrupteur « simulateur-credit-immo » est désactivé.
@RestController
public class SimulateurImmobilierController {

	static final String TROP_DE_DEMANDES = "Trop de simulations en peu de temps : réessayez dans une minute.";
	private static final String COOKIE = ConnexionController.COOKIE_SESSION;
	private static final String VISITEUSE = "/simulateur-credit-immo";
	private static final String CLIENTE = "/mon-simulateur-credit-immo";

	private final SimulateurImmobilier simulateur;
	private final DecouvertePretImmobilier decouverte;
	private final FicheAssurance fiche;
	private final LimiteDeDebit limite;

	public SimulateurImmobilierController(SimulateurImmobilier simulateur, DecouvertePretImmobilier decouverte,
			FicheAssurance fiche, LimiteDeDebit limite) {
		this.simulateur = simulateur;
		this.decouverte = decouverte;
		this.fiche = fiche;
		this.limite = limite;
	}

	public record Refus(String message, Map<String, String> champs) {
	}

	@GetMapping(VISITEUSE)
	public Hypotheses hypotheses() {
		return simulateur.hypotheses();
	}

	@PostMapping(VISITEUSE + "/simulations")
	public ResponseEntity<Object> simuler(@RequestBody(required = false) Demande demande, HttpServletRequest requete) {
		return limiter(requete, () -> simulateur.simuler(demande));
	}

	@GetMapping("/decouverte-credit-immo")
	public DecouvertePretImmobilier.Contenu decouvrir() {
		return decouverte.contenu();
	}

	@GetMapping("/fiche-assurance-emprunteur")
	public FicheAssurance.Fiche ficheAssurance() {
		simulateur.exigerActive();
		return fiche.lire();
	}

	@PostMapping(VISITEUSE + "/frais-notaire")
	public ResponseEntity<Object> estimerFraisNotaire(@RequestBody(required = false) Achat achat,
			HttpServletRequest requete) {
		return limiter(requete, () -> simulateur.estimerFraisNotaire(achat));
	}

	private ResponseEntity<Object> limiter(HttpServletRequest requete, Supplier<Object> calcul) {
		if (!limite.autoriser(requete.getRemoteAddr(), System.currentTimeMillis())) {
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "60")
					.body(new Refus(TROP_DE_DEMANDES, Map.of()));
		}
		return ResponseEntity.ok(calcul.get());
	}

	@GetMapping(CLIENTE)
	public Hypotheses hypothesesDeLaCliente(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return simulateur.hypothesesDeLaCliente(jetonSession);
	}

	@PostMapping(CLIENTE + "/simulations")
	public Resultat simulerPourLaCliente(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		return simulateur.simulerPourLaCliente(jetonSession, demande);
	}

	@ExceptionHandler(SimulationImmoRefusee.class)
	public ResponseEntity<Refus> refusee(SimulationImmoRefusee refus) {
		HttpStatus statut = refus.getChamps().isEmpty() ? HttpStatus.UNPROCESSABLE_CONTENT : HttpStatus.BAD_REQUEST;
		return ResponseEntity.status(statut).body(new Refus(refus.getMessage(), refus.getChamps()));
	}

	@ExceptionHandler(BaremeIndisponible.class)
	public ResponseEntity<Refus> baremeIndisponible(BaremeIndisponible refus) {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Refus(refus.getMessage(), Map.of()));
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
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus("Aucun compte courant", Map.of()));
	}

}
