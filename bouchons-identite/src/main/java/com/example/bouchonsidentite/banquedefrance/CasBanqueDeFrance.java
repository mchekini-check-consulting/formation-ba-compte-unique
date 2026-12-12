package com.example.bouchonsidentite.banquedefrance;

// CU-373 : cas de test du bouchon de la Banque de France, choisi par la testeuse pour la personne consultée.
// Sans cas choisi : SANS_INCIDENT.
public enum CasBanqueDeFrance {
	/** Aucun incident de paiement. */
	SANS_INCIDENT,
	/** Critère 1 : la personne a un incident de paiement. */
	INCIDENT,
	/** Service de la Banque de France indisponible. */
	INDISPONIBLE
}
