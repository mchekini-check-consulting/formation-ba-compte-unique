package com.example.compteunique.virement;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
import com.example.compteunique.credit.DocumentImmobilierController;
import com.example.compteunique.virement.DemandeVirement.Statut;
import com.example.compteunique.virement.DemandesVirement.Vue;
import com.example.compteunique.virement.SeuilAtteint.Seuil;
import com.example.compteunique.virement.VirementService.Execution;
import com.example.compteunique.virement.VirementService.Recapitulatif;

// CU-147 (US-21) : virement vers un de mes bénéficiaires (session obligatoire).
// POST /virements                  : {"beneficiaireId", "montant" (euros, « 12,50 »), "libelle"} -> récapitulatif,
//                                     code SMS envoyé (202). Rien n'est débité.
// POST /virements/{id}/signature   : {"code"} -> virement exécuté, nouveau solde.
// CU-707, demandes au conseiller (gros virements) :
// GET  /virements/demandes                    : demandes de la cliente.
// POST /virements/demandes                    : formulaire (cle, beneficiaireId, montant, libelle, motif, fichier) -> bloqué (201).
// POST /virements/demandes/{id}/annulation    : {"statut" affiché} ; POST /virements/demandes/{id}/code : code SMS (202).
// GET  /virements/demandes/{id}/justificatif  : le fichier déposé.
// Refus : {"message", "termine"} avec le message exact du ticket.
@RestController
@RequestMapping("/virements")
public class VirementController {

	static final String SANS_COMPTE = "Aucun compte courant";

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final VirementService service;
	private final DemandesVirement demandes;

	public VirementController(VirementService service, DemandesVirement demandes) {
		this.service = service;
		this.demandes = demandes;
	}

	/** Seuil atteint : l'écran propose la demande au conseiller, sauf si aucun document ne peut être déposé. */
	public record RefusSeuil(String message, boolean termine, Seuil seuil, long totalCentimes, long seuilCentimes,
			boolean depotPossible, String messageDepot, boolean environnementTest) {
	}

	public record Annulation(Statut statut) {
	}

	public record Demande(Long beneficiaireId, String montant, String libelle) {
	}

	public record Code(String code) {
	}

	public record Refus(String message, boolean termine) {
	}

	@PostMapping
	public ResponseEntity<Recapitulatif> preparer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestBody(required = false) Demande demande) {
		Demande lue = demande == null ? new Demande(null, null, null) : demande;
		return ResponseEntity.status(HttpStatus.ACCEPTED)
				.body(service.preparer(jetonSession, lue.beneficiaireId(), lue.montant(), lue.libelle()));
	}

	@PostMapping("/{virementId}/signature")
	public Execution signer(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable Long virementId, @RequestBody(required = false) Code code) {
		return service.signer(jetonSession, virementId, code == null ? null : code.code());
	}

	@GetMapping("/demandes")
	public List<Vue> demandes(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return demandes.lister(jetonSession);
	}

	@PostMapping("/demandes")
	@ResponseStatus(HttpStatus.CREATED)
	public Vue demander(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@RequestParam(name = "cle", required = false) String cle,
			@RequestParam(name = "beneficiaireId", required = false) Long beneficiaireId,
			@RequestParam(name = "montant", required = false) String montant,
			@RequestParam(name = "libelle", required = false) String libelle,
			@RequestParam(name = "motif", required = false) String motif,
			@RequestParam(name = "fichier", required = false) List<MultipartFile> fichier) {
		return demandes.creer(jetonSession, cle, beneficiaireId, montant, libelle, motif, fichier);
	}

	@PostMapping("/demandes/{id}/annulation")
	public Vue annuler(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable Long id,
			@RequestBody Annulation annulation) {
		return demandes.annuler(jetonSession, id, annulation.statut());
	}

	@PostMapping("/demandes/{id}/code")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public Recapitulatif envoyerCode(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable Long id) {
		return demandes.envoyerCode(jetonSession, id);
	}

	@GetMapping("/demandes/{id}/justificatif")
	public ResponseEntity<byte[]> justificatif(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable Long id) {
		return DocumentImmobilierController.reponse(demandes.justificatif(jetonSession, id));
	}

	@ExceptionHandler(SeuilAtteint.class)
	public ResponseEntity<RefusSeuil> seuil(SeuilAtteint s) {
		boolean depot = demandes.depotPossible();
		return ResponseEntity.status(s.getStatut()).body(new RefusSeuil(s.getMessage(), s.isTermine(), s.getSeuil(),
				s.getTotalCentimes(), s.getSeuilCentimes(), depot, depot ? null : JustificatifsVirement.DEPOT_IMPOSSIBLE,
				demandes.environnementTest()));
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage(), refus.isTermine()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(SANS_COMPTE, true));
	}

}
