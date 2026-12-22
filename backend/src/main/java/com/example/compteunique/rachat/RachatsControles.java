package com.example.compteunique.rachat;

import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.rachat.Rachats.Vue;

/**
 * AV-11 (CU-340) : gel des avoirs contrôlé avant l'envoi du code de signature, hors transaction (jusqu'à 4 essais de
 * 5 secondes), comme pour une souscription. Refus sans la raison pour la cliente ; aucun ordre n'existe encore.
 */
@Service
@Loggable
public class RachatsControles {

	private final Rachats rachats;
	private final ControleConformite conformite;

	public RachatsControles(Rachats rachats, ControleConformite conformite) {
		this.rachats = rachats;
		this.conformite = conformite;
	}

	@LogMetier(message = "code de rachat envoyé", messageEchec = "rachat refusé")
	public Vue envoyerCode(String jetonSession, UUID id) {
		Activite.sansLigne(); // l'action est la signature ; seul un refus a sa ligne
		try {
			Optional<UUID> cliente = rachats.clienteAControler(jetonSession, id);
			if (cliente.isPresent()) {
				Activite.cliente(cliente.get());
				Verdict verdict = conformite.controlerRachat(cliente.get(), Produit.AV);
				if (!verdict.poursuivre()) {
					throw new DemandeRefusee(HttpStatus.CONFLICT, verdict.message());
				}
			}
			return rachats.envoyerCode(jetonSession, id);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(Rachats.motif(refus));
			throw refus;
		}
	}

}
