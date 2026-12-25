package com.example.compteunique.souscription;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.souscription.GestionAvantSignature.DemandeGestion;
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

	/**
	 * CU-528 : choix de la gestion et des supports avant la signature. Avec des unités de compte, le contrôle des supports
	 * (CU-348 : PPE, gel des avoirs) est refait par le serveur ; sans résultat favorable, seul le fonds en euros est
	 * accepté. Comme pour le versement, un choix accepté n'a pas de ligne, un refus a la sienne.
	 */
	@LogMetier(message = "gestion choisie", messageEchec = "souscription refusée")
	public Etat choisirGestion(String jetonSession, Produit produit, DemandeGestion demande) {
		Activite.sansLigne();
		Activite.produit(produit);
		try {
			DemandeSignature enCours = souscriptions.verifierAvantGestion(jetonSession, produit);
			Activite.cliente(enCours.cliente());
			if (GestionAvantSignature.avecUnitesDeCompte(demande)) {
				GestionAvantSignature.exigerSupportsAccordes(
						Optional.of(conformite.controlerProposition(enCours.cliente(), produit,
								enCours.porteeDesSupports())));
			}
			return souscriptions.choisirGestion(jetonSession, produit, demande);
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
