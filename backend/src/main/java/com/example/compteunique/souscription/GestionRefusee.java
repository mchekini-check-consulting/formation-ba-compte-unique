package com.example.compteunique.souscription;

import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;

/** CU-528, CU-343 : gestion, répartition ou clause refusée avant la signature, avec l'étape du tunnel où la cliente doit revenir. */
public class GestionRefusee extends DemandeRefusee {

	private static final long serialVersionUID = 1L;

	/** Étape du tunnel à corriger. */
	public enum EtapeACorriger {
		VERSEMENT, GESTION, SUPPORTS
	}

	private final EtapeACorriger etape;
	private final String motif;

	GestionRefusee(HttpStatus statut, String message, EtapeACorriger etape, String motif) {
		super(statut, message);
		this.etape = etape;
		this.motif = motif;
	}

	public EtapeACorriger getEtape() {
		return etape;
	}

	/** Code lisible pour les logs métier (CU-543), jamais de donnée de la cliente. */
	public String getMotif() {
		return motif;
	}

}
