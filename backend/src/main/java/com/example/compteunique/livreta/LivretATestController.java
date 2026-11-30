package com.example.compteunique.livreta;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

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

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.livreta.LivretAController.Refus;
import com.example.compteunique.livreta.LivretAService.Suivi;
import com.example.compteunique.recette.JournalRecette;

// CU-295 critère 5 : « Simuler l'expiration du délai », en environnement de test seulement
// (app.test.livret-a-simule ; false en preprod et prod, helm.yaml : 404).
// GET  /test/livret-a?identifiant=... : {demande, controle} de la cliente dont l'identifiant est saisi (sans session).
// GET  /test/livret-a/identite : démarches PPE en attente de l'accord d'un responsable (page /test/ppe).
// POST /test/livret-a/demandes/{reference}/expiration-delai : demande transmise et sans réponse -> conseiller
// alerté, comme au bout de 2 jours ouvrés.
// POST /test/livret-a/identite/{reference}/validation-responsable : CU-28, PPE validée par un responsable.
// CU-296 (pas encore de back-office conseiller) :
// POST /test/livret-a/demandes/{reference}/certificat/validation : certificat validé, l'ouverture reprend.
// POST /test/livret-a/demandes/{reference}/certificat/refus      : {"motif"} certificat refusé, nouveau dépôt possible.
// L'expiration de la date limite se teste en avançant la date métier (CU-380, /test/date-metier).
@RestController
@RequestMapping("/test/livret-a")
@ConditionalOnProperty(name = "app.test.livret-a-simule", havingValue = "true")
public class LivretATestController {

	private static final String PAGE = "/test/livret-a";
	private static final String CERTIFICAT = "Certificat de clôture";

	private final LivretAService service;
	private final IdentiteLivretAService identites;
	private final ClotureLivretAService clotures;
	private final CompteService comptes;
	private final JournalRecette journal;

	public LivretATestController(LivretAService service, IdentiteLivretAService identites,
			ClotureLivretAService clotures, CompteService comptes, JournalRecette journal) {
		this.comptes = comptes;
		this.journal = journal;
		this.service = service;
		this.identites = identites;
		this.clotures = clotures;
	}

	/** Page sans session : seulement ce que les simulations utilisent, aucune donnée de la cliente. */
	public record DemandeEnCours(String reference, StatutDemandeLivretA statut, String message,
			OffsetDateTime interrogationLe, boolean retard) {

		static DemandeEnCours de(Suivi suivi) {
			DemandeLivretAVue vue = DemandeLivretAVue.de(suivi);
			return new DemandeEnCours(vue.reference(), vue.statut(), vue.message(), vue.interrogationLe(), vue.retard());
		}

	}

	public record ControleEnCours(String reference, StatutControleIdentite statut, String message) {
	}

	public record Demarche(DemandeEnCours demande, ControleEnCours controle) {
	}

	/** CU-28 : démarche PPE en attente ; cliente : identifiant masqué. */
	public record EnAttente(String reference, String cliente, OffsetDateTime demandeeLe) {
	}

	@GetMapping
	public Demarche demarche(@RequestParam("identifiant") String identifiant) {
		UUID cliente = comptes.compteParIdentifiant(identifiant).getCustomerId();
		return new Demarche(service.etat(cliente).map(DemandeEnCours::de).orElse(null),
				identites.dernierControle(cliente).map(ControleIdentiteVue::de)
						.map(c -> new ControleEnCours(c.reference(), c.statut(), c.message())).orElse(null));
	}

	@GetMapping("/identite")
	public List<EnAttente> enAttente() {
		return identites.enAttenteResponsable().stream().map(c -> new EnAttente(c.getReference(),
				comptes.identifiantMasque(c.getCustomerId()), DateMetier.heureDeParis(c.getCreeLe()))).toList();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE, false));
	}

	/** CU-296 : motif saisi par la testeuse pour un refus simulé. */
	public record RefusCertificat(String motif) {
	}

	/** CU-296 : « Simuler la validation du certificat par un conseiller » ; l'ouverture reprend. */
	@PostMapping("/demandes/{reference}/certificat/validation")
	public DemandeEnCours validerCertificat(@PathVariable String reference) {
		DemandeEnCours vue = DemandeEnCours.de(service.suivi(clotures.simulerValidation(reference)));
		journal.enregistrer(PAGE, CERTIFICAT, "CERTIFICAT_A_VERIFIER", vue.statut());
		return vue;
	}

	/** CU-296 : « Simuler le refus du certificat par un conseiller », avec un motif. */
	@PostMapping("/demandes/{reference}/certificat/refus")
	public DemandeEnCours refuserCertificat(@PathVariable String reference,
			@RequestBody(required = false) RefusCertificat refus) {
		DemandeEnCours vue = DemandeEnCours.de(service.suivi(clotures.simulerRefus(reference, refus == null ? null : refus.motif())));
		journal.enregistrer(PAGE, CERTIFICAT, "CERTIFICAT_A_VERIFIER", vue.statut());
		return vue;
	}

	@PostMapping("/demandes/{reference}/expiration-delai")
	public DemandeEnCours expirerDelai(@PathVariable String reference) {
		DemandeEnCours vue = DemandeEnCours.de(new Suivi(service.simulerExpirationDelai(reference), null));
		journal.enregistrer(PAGE, "Délai de l'administration fiscale", "en cours", "expiré");
		return vue;
	}

	/** CU-28 critère 9 (test) : « Simuler la validation du responsable » pour une personne politiquement exposée. */
	@PostMapping("/identite/{reference}/validation-responsable")
	public ControleIdentiteVue validerParResponsable(@PathVariable String reference) {
		ControleIdentiteLivretA controle = identites.validerParResponsable(reference);
		journal.enregistrer(PAGE, "Livret A, cliente " + comptes.identifiantMasque(controle.getCustomerId()),
				StatutControleIdentite.ATTENTE_RESPONSABLE, controle.getStatut());
		return ControleIdentiteVue.de(new IdentiteLivretAService.Suivi(controle, null));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return LivretAController.reponseDe(refus);
	}

}
