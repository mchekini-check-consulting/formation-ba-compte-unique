package com.example.compteunique.conformite;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.Controle.Operation;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.datemetier.DateMetier;

// CU-10 : page /test/ppe, en attendant un écran pour les responsables (sans session). Absente en preprod et prod
// (interrupteur « Outils de test »). Les clientes y sont désignées par leur identifiant masqué.
// GET  /test/ppe               : {arretees, decisions}.
// POST /test/ppe/{id}/decision : {accord, responsable, motif} ; POST /test/ppe/{id}/cloture : gel ou sans réponse.
// Les démarches PPE du Livret A (CU-28, « Accorder » seul) restent sur /test/livret-a/identite.
@RestController
@RequestMapping("/test/ppe")
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class PpeTestController {

	private final RegistreControles registre;
	private final CompteService comptes;

	public PpeTestController(RegistreControles registre, CompteService comptes) {
		this.registre = registre;
		this.comptes = comptes;
	}

	public record Demande(Long id, String cliente, Operation operation, Produit produit, Statut statut, int essais,
			OffsetDateTime controleLe, OffsetDateTime alerteConformiteLe, OffsetDateTime conseillerAlerteLe,
			String responsable, String motif, OffsetDateTime decideLe, OffsetDateTime informeeLe) {
	}

	public record Etat(List<Demande> arretees, List<Demande> decisions) {
	}

	public record Decision(boolean accord, String responsable, String motif) {
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Etat etat() {
		return new Etat(registre.arretes().stream().map(this::vue).toList(),
				registre.decisions().stream().map(this::vue).toList());
	}

	@PostMapping("/{id}/decision")
	public Demande decider(@PathVariable("id") Long id, @RequestBody Decision decision) {
		return vue(registre.decider(id, decision.accord(), decision.responsable(), decision.motif()));
	}

	@PostMapping("/{id}/cloture")
	public Demande clore(@PathVariable("id") Long id) {
		return vue(registre.cloreEnTest(id));
	}

	private Demande vue(Controle c) {
		return new Demande(c.getId(), comptes.identifiantMasque(c.getCustomerId()), c.getOperation(), c.getProduit(),
				c.getStatut(), c.getEssais(), paris(c.getControleLe()), paris(c.getAlerteConformiteLe()),
				paris(c.getConseillerAlerteLe()), c.getResponsable(), c.getMotif(), paris(c.getDecideLe()),
				paris(c.getInformeeLe()));
	}

	private static OffsetDateTime paris(OffsetDateTime date) {
		return date == null ? null : DateMetier.heureDeParis(date);
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

}
