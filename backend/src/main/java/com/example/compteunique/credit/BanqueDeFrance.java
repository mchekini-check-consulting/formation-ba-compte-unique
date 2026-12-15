package com.example.compteunique.credit;

import java.time.LocalDate;

/**
 * CU-367 : consultation du fichier des incidents de paiement de la Banque de France pour une demande de crédit. En
 * local, dev et qualif : bouchon de bouchons-identite (CU-373), dont la testeuse choisit le résultat sur
 * /test/scenarios ; aucune adresse (preprod, prod pour l'instant) : service indisponible.
 */
public interface BanqueDeFrance {

	enum Resultat {
		AUCUN_INCIDENT, INCIDENT_DE_PAIEMENT, INDISPONIBLE
	}

	/** Personne consultée ; casDeTest (SANS_INCIDENT, INCIDENT, INDISPONIBLE) pris en compte par le bouchon seul. */
	record Personne(String nom, String prenoms, LocalDate dateNaissance) {
	}

	/** Jamais d'exception : toute absence de réponse est INDISPONIBLE. */
	Resultat consulter(String demandeId, Personne personne, String casDeTest);

}
