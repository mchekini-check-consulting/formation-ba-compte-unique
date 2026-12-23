package com.example.compteunique.clausedeces;

/** CU-343 / CU-620 : les trois choix de la cliente pour le capital en cas de décès. */
public enum TypeClause {

	/** Texte de {@link ClauseStandard}. */
	STANDARD,

	/** Personnes nommées, avec leur quote-part. */
	NOMMEE,

	/** Aucun bénéficiaire : le capital entre dans la succession. */
	AUCUN

}
