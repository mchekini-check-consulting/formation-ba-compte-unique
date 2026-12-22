package com.example.compteunique.rachat;

import java.util.UUID;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.logging.Loggable;

/**
 * AV-11 (CU-340, PO 22/12/2026) : chaque minute, verse les paiements calculés, après un contrôle du gel des avoirs fait
 * hors transaction (jusqu'à 20 secondes). L'échec d'un virement n'empêche pas les suivants.
 */
@Service
@Loggable
public class VirementsRachats {

	private final PaiementRepository paiements;
	private final CreditRachats credits;
	private final ControleConformite conformite;
	private final AlertesEquipe alertes;

	public VirementsRachats(PaiementRepository paiements, CreditRachats credits, ControleConformite conformite,
			AlertesEquipe alertes) {
		this.paiements = paiements;
		this.credits = credits;
		this.conformite = conformite;
		this.alertes = alertes;
	}

	@Scheduled(fixedDelayString = "${app.rachats.virement-ms:60000}",
			initialDelayString = "${app.rachats.virement-ms:60000}")
	public void verser() {
		for (Long id : paiements.aVerser()) {
			try {
				UUID cliente = credits.cliente(id);
				credits.terminer(id, conformite.controlerRachat(cliente, Produit.AV).statut());
			} catch (RuntimeException panne) {
				alertes.signalerUneFois(CalculPaiements.ORIGINE_ALERTE, "Virement de rachat en échec technique ("
						+ panne.getClass().getSimpleName() + ") : paiement " + id + ", nouvel essai chaque minute.");
			}
		}
	}

}
