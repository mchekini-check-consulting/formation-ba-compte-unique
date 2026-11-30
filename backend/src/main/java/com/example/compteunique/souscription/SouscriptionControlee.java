package com.example.compteunique.souscription;

import org.springframework.stereotype.Service;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.ControleConformite;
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

	public Etat envoyerCode(String jetonSession, Produit produit) {
		DemandeSignature demande = souscriptions.verifierAvantCode(jetonSession, produit);
		return conformite.controlerSouscription(demande.cliente(), produit, demande.souscriptionId()).poursuivre()
				? souscriptions.envoyerCode(jetonSession, produit)
				: souscriptions.etat(jetonSession, produit);
	}

}
