package com.example.compteunique.virement;

import java.time.OffsetDateTime;
import java.util.List;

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
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.virement.VirementService.Execution;

// CU-147 critère 14 : bouchon « Simuler un refus de la banque destinataire », en environnement de test seulement
// (app.test.virements-simules, comme CU-143 et CU-144). Hors test, ce contrôleur n'est pas créé : 404.
// GET  /test/virements?identifiant=... : {ibanMasque, executes} de la cliente dont l'identifiant est saisi (sans session).
// POST /test/virements/{id}/refus {"motif"} : virement exécuté -> recrédité, statut « refusé » avec le motif.
@RestController
@RequestMapping("/test/virements")
@ConditionalOnProperty(name = "app.test.virements-simules", havingValue = "true")
public class RefusBanqueTestController {

	private final VirementService service;

	private final CompteService comptes;
	private final JournalRecette journal;

	public RefusBanqueTestController(VirementService service, CompteService comptes, JournalRecette journal) {
		this.service = service;
		this.comptes = comptes;
		this.journal = journal;
	}

	/** Un virement exécuté vers un bénéficiaire, que la banque destinataire peut refuser. */
	public record VirementExecute(Long virementId, OffsetDateTime date, String libelle, long montantCentimes) {
	}

	/** Compte courant (IBAN masqué : page sans session) et virements exécutés. */
	public record Compte(String ibanMasque, List<VirementExecute> executes) {
	}

	@GetMapping
	public Compte compte(@RequestParam("identifiant") String identifiant) {
		var compte = comptes.compteParIdentifiant(identifiant);
		return new Compte(compte.getIbanMasque(), comptes.mouvements(compte).stream()
				.filter(m -> m.isSortant() && m.getVirementId() != null && "EXECUTE".equals(m.getStatutVirement()))
				.map(m -> new VirementExecute(m.getVirementId(), m.getEffectueLe(), m.getLibelle(),
						m.getMontantCentimes()))
				.toList());
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> inconnue() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(CompteService.CLIENTE_INCONNUE));
	}

	public record Motif(String motif) {
	}

	public record Refus(String message) {
	}

	@PostMapping("/{virementId}/refus")
	public Execution refuser(@PathVariable Long virementId, @RequestBody(required = false) Motif motif) {
		Execution refuse = service.refuserParBanque(virementId, motif == null ? null : motif.motif());
		journal.enregistrer("/test/virements", "Virement " + virementId, "exécuté", "refusé");
		return refuse;
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

}
