package com.example.compteunique.execution;

import java.math.BigDecimal;

/**
 * CU-377 : échanges avec les sociétés de gestion, simulées par un bouchon au départ (ADR-001, section 2, point 7).
 */
interface SocieteDeGestion {

	/** Réponse à un ordre net ; motif rempli seulement pour un rejet. */
	record Reponse(boolean acceptee, String motif) {

		static Reponse accepter() {
			return new Reponse(true, null);
		}

		static Reponse rejeter(String motif) {
			return new Reponse(false, motif);
		}

	}

	/** Transmet l'ordre net du jour d'un support. */
	Reponse transmettre(String codeIsin, Sens sens, BigDecimal montant);

	/** Vrai si le support est suspendu (contrôle du support d'arrivée avant de vendre, décision PO D7). */
	boolean estSuspendu(String codeIsin);

}
