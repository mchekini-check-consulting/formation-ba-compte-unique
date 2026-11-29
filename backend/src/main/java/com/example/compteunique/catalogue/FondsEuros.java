package com.example.compteunique.catalogue;

/**
 * Décision PO du 29/11/2026 (D2) : code réservé du fonds en euros, accepté par les ordres. Il n'est pas dans le fichier
 * du catalogue : ni code ISIN, ni valeur liquidative, ni parts. Le produit (PER ou assurance vie) vient du contrat.
 */
public final class FondsEuros {

	public static final String CODE = "FONDS_EUROS";

	private FondsEuros() {
	}

	public static boolean est(String codeSupport) {
		return CODE.equals(codeSupport);
	}

}
