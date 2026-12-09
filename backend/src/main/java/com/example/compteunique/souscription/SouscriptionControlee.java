package com.example.compteunique.souscription;

import org.springframework.stereotype.Service;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.souscription.SouscriptionService.DemandeSignature;
import com.example.compteunique.souscription.SouscriptionService.Etat;

/**
 * CU-10, PER-04, AV-01 : quand la cliente valide sa souscription (demande du code de signature), le contrôle gel des
 * avoirs et PPE est refait par le serveur. Le code n'est envoyé que si le contrôle le permet ; sinon l'état renvoyé
 * porte le message. Hors transaction : le service de contrôle peut mettre 20 secondes à ne pas répondre.
 */
@Service
@Loggable
public class SouscriptionControlee {

	private final SouscriptionService souscriptions;
	private final ControleConformite conformite;

	public SouscriptionControlee(SouscriptionService souscriptions, ControleConformite conformite) {
		this.souscriptions = souscriptions;
		this.conformite = conformite;
	}

	/** CU-543 : une ligne « souscription en attente » quand le contrôle arrête la souscription (PPE, gel, sans réponse). */
	@LogMetier(message = "souscription en attente", messageEchec = "souscription refusée")
	public Etat envoyerCode(String jetonSession, Produit produit) {
		try {
			return envoyerCodeControle(jetonSession, produit);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(SouscriptionService.motif(refus));
			throw refus;
		}
	}

	private Etat envoyerCodeControle(String jetonSession, Produit produit) {
		DemandeSignature demande = souscriptions.verifierAvantCode(jetonSession, produit);
		Activite.cliente(demande.cliente());
		Activite.produit(produit);
		Verdict verdict = conformite.controlerSouscription(demande.cliente(), produit, demande.souscriptionId());
		if (verdict.poursuivre()) {
			Activite.sansLigne();
			return souscriptions.envoyerCode(jetonSession, produit);
		}
		Activite.motif(verdict.statut().name());
		return souscriptions.etat(jetonSession, produit);
	}

}
