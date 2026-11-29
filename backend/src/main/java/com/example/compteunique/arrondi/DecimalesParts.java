package com.example.compteunique.arrondi;

import java.math.BigDecimal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Décision PO du 29/11/2026 (D3) : nombre de décimales des parts, en paramètre (app.parts.decimales, 6). Avec 4,
 * 3 000 € à 9 082,68 € de VL se reliraient 3 000,01 €. Au plus 6 : les colonnes des parts en gardent 6.
 */
@Component
public class DecimalesParts {

	static final int MAXIMUM = 6;

	private final int decimales;

	public DecimalesParts(@Value("${app.parts.decimales:6}") int decimales) {
		if (decimales < 0 || decimales > MAXIMUM) {
			throw new IllegalArgumentException("app.parts.decimales doit être compris entre 0 et " + MAXIMUM);
		}
		this.decimales = decimales;
	}

	/** Nombre de parts = montant ÷ valeur liquidative. */
	public BigDecimal parts(BigDecimal montant, BigDecimal valeurLiquidative) {
		return montant.divide(valeurLiquidative, decimales, Arrondi.MODE);
	}

}
