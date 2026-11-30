package com.example.compteunique.arrondi;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Décision PO du 29/11/2026 : une seule règle d'arrondi dans toute l'application, au plus proche et la moitié vers le
 * haut (25,625 → 25,63), pour les montants en euros, les prix moyens et les parts. Seule exception : une story qui
 * impose autre chose (quota de non coté d'AV-07, arrondi au centime supérieur).
 */
public final class Arrondi {

	public static final RoundingMode MODE = RoundingMode.HALF_UP;

	private static final int CENTIMES = 2;

	private Arrondi() {
	}

	/** Montant (ou prix moyen) en euros, au centime. */
	public static BigDecimal euros(BigDecimal montant) {
		return montant.setScale(CENTIMES, MODE);
	}

	/** Quotient en euros, au centime. */
	public static BigDecimal euros(BigDecimal dividende, BigDecimal diviseur) {
		return dividende.divide(diviseur, CENTIMES, MODE);
	}

}
