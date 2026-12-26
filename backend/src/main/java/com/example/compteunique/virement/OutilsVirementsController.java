package com.example.compteunique.virement;

import java.time.LocalDateTime;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.DocumentImmobilierController;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.virement.DemandeVirement.Statut;
import com.example.compteunique.virement.SeuilAtteint.Seuil;
import com.example.compteunique.virement.VirementsFictifs.Totaux;

// CU-707 : page /test/virements-a-valider, en attendant l'outil des conseillers (sans session). Absente en preprod et prod
// (interrupteur « Outils de test »). Les clientes y sont désignées par leur identifiant masqué.
// GET  /test/virements-a-valider                     : {enAttente, decidees}.
// POST /test/virements-a-valider/{id}/justificatif   : le fichier ; son ouverture est notée, obligatoire avant de décider.
// POST /test/virements-a-valider/{id}/decision       : {accord, motif}.
// POST /test/virements-a-valider/{id}/retard         : simule le délai dépassé.
// GET, POST, DELETE /test/virements-a-valider/fictifs : virements passés fictifs d'une cliente.
@RestController
@RequestMapping("/test/virements-a-valider")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class OutilsVirementsController {

	private final DemandesVirement demandes;
	private final VirementsFictifs fictifs;
	private final CompteService comptes;

	OutilsVirementsController(DemandesVirement demandes, VirementsFictifs fictifs, CompteService comptes) {
		this.demandes = demandes;
		this.fictifs = fictifs;
		this.comptes = comptes;
	}

	public record Demande(Long id, String cliente, long montantCentimes, String nomBeneficiaire, String ibanMasque, Seuil seuil,
			long totalCentimes, long seuilCentimes, String motif, OffsetDateTime echeance, String conseiller,
			boolean justificatifOuvert, Statut statut, String decidePar, OffsetDateTime decideLe, String motifDecision) {
	}

	public record Etat(List<Demande> enAttente, List<Demande> decidees) {
	}

	public record Decision(boolean accord, String motif) {
	}

	public record Fictif(String identifiant, LocalDateTime le, String montant) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat etat() {
		return new Etat(demandes.enAttente().stream().map(this::vue).toList(),
				demandes.decidees().stream().map(this::vue).toList());
	}

	@PostMapping("/{id}/justificatif")
	public ResponseEntity<byte[]> justificatif(@PathVariable Long id) {
		return DocumentImmobilierController.reponse(demandes.ouvrirJustificatif(id));
	}

	@PostMapping("/{id}/decision")
	public Etat decider(@PathVariable Long id, @RequestBody Decision decision) {
		demandes.decider(id, decision.accord(), decision.motif());
		return etat();
	}

	@PostMapping("/{id}/retard")
	public Etat retard(@PathVariable Long id) {
		demandes.simulerRetard(id);
		return etat();
	}

	@GetMapping("/fictifs")
	public Totaux totaux(@RequestParam("identifiant") String identifiant) {
		return fictifs.totaux(identifiant);
	}

	@PostMapping("/fictifs")
	public Totaux ajouter(@RequestBody Fictif fictif) {
		return fictifs.ajouter(fictif.identifiant(), fictif.le(), fictif.montant());
	}

	@DeleteMapping("/fictifs")
	public Totaux effacer(@RequestParam("identifiant") String identifiant) {
		return fictifs.effacer(identifiant);
	}

	private Demande vue(DemandeVirement d) {
		return new Demande(d.getId(), comptes.identifiantMasque(d.getCustomerId()), d.getMontantCentimes(),
				d.getNomBeneficiaire(), IbanBeneficiaire.masquer(d.getIbanBeneficiaire()), d.getSeuil(), d.getTotalCentimes(),
				d.getSeuilCentimes(), d.getMotif(), DateMetier.heureDeParis(d.getEcheance()), d.getConseiller(),
				d.getJustificatifOuvertLe() != null, d.getStatut(), d.getDecidePar(),
				d.getDecideLe() == null ? null : DateMetier.heureDeParis(d.getDecideLe()), d.getMotifDecision());
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

}
