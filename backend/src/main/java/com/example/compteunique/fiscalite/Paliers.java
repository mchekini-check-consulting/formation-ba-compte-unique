package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * CU-555 à CU-557 : liste de paramètres par palier (année ou âge), écrite « clé=valeur;clé=valeur » (point décimal).
 * Une valeur s'applique à partir de sa clé jusqu'à la clé suivante ; avant la première clé, la première valeur.
 */
public final class Paliers {

	private final NavigableMap<Integer, BigDecimal> valeurs;

	private Paliers(NavigableMap<Integer, BigDecimal> valeurs) {
		this.valeurs = valeurs;
	}

	/** Vide si le texte est mal écrit (clé entière, valeur décimale positive, au moins un palier, clés uniques). */
	public static Paliers lire(String texte) {
		if (texte == null || texte.isBlank()) {
			return null;
		}
		NavigableMap<Integer, BigDecimal> valeurs = new TreeMap<>();
		for (String palier : texte.split(";")) {
			String[] cleValeur = palier.split("=");
			if (cleValeur.length != 2) {
				return null;
			}
			try {
				BigDecimal valeur = new BigDecimal(cleValeur[1].strip());
				if (valeur.signum() < 0 || valeurs.put(Integer.parseInt(cleValeur[0].strip()), valeur) != null) {
					return null;
				}
			} catch (NumberFormatException e) {
				return null;
			}
		}
		return new Paliers(valeurs);
	}

	/** Valeur du palier qui contient la clé. */
	public BigDecimal valeur(int cle) {
		Map.Entry<Integer, BigDecimal> palier = valeurs.floorEntry(cle);
		return (palier == null ? valeurs.firstEntry() : palier).getValue();
	}

	/** Valeur interpolée entre les deux clés qui encadrent la clé ; au-delà des bornes, la valeur de la borne. */
	public double interpoler(int cle) {
		Map.Entry<Integer, BigDecimal> avant = valeurs.floorEntry(cle);
		Map.Entry<Integer, BigDecimal> apres = valeurs.ceilingEntry(cle);
		if (avant == null || apres == null || avant.getKey().equals(apres.getKey())) {
			return (avant == null ? apres : avant).getValue().doubleValue();
		}
		double part = (double) (cle - avant.getKey()) / (apres.getKey() - avant.getKey());
		return avant.getValue().doubleValue() + part * (apres.getValue().doubleValue() - avant.getValue().doubleValue());
	}

	public int derniereCle() {
		return valeurs.lastKey();
	}

	public Map<Integer, BigDecimal> enListe() {
		return java.util.Collections.unmodifiableMap(valeurs);
	}

}
