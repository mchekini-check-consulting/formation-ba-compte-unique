package com.example.compteunique.documents;

// CU-34 : types de documents signés conservés dans « Mes documents ».
public enum TypeDocument {

	CONVENTION_LIVRET_A,

	/** CU-367 : explication écrite du refus d'une demande de crédit (signeLe = date du courrier). */
	EXPLICATION_REFUS_CREDIT,

	/** CU-368 : offre de prêt personnel envoyée (signeLe = date d'envoi). */
	OFFRE_PRET,

	/** CU-369 : offre de prêt acceptée et signée par code SMS (signeLe = date d'acceptation). */
	OFFRE_PRET_ACCEPTEE

}
