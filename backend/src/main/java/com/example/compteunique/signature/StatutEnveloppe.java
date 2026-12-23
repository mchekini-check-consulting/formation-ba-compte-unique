package com.example.compteunique.signature;

public enum StatutEnveloppe {
	/** Code SMS envoyé, en attente de saisie. */
	ENVOYEE,
	/** Code expiré : un nouveau code peut être demandé (une seule relance). */
	EXPIREE,
	/** CU-573 : reprise validée ; l'ancien code n'est plus accepté, un nouveau doit partir (hors relance autorisée). */
	A_RENVOYER,
	SIGNEE,
	ANNULEE
}
