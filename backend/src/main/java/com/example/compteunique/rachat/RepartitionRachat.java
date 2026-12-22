package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AV-11 (CU-340) : montant réparti sur les supports au prorata de leur montant disponible. Arrondi au centime inférieur,
 * puis un centime de plus aux plus grands restes : la somme est exactement le montant, aucun support ne dépasse son
 * disponible, aucune ligne à 0 €.
 */
final class RepartitionRachat {

	private static final BigDecimal CENTIME = new BigDecimal("0.01");

	private record Reste(String support, BigDecimal valeur) {
	}

	private RepartitionRachat() {
	}

	/** Montant au plus égal au total disponible. */
	static Map<String, BigDecimal> repartir(BigDecimal montant, Map<String, BigDecimal> disponibles) {
		BigDecimal total = disponibles.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
		Map<String, BigDecimal> parts = new LinkedHashMap<>();
		List<Reste> restes = new ArrayList<>();
		BigDecimal manque = montant;
		for (Map.Entry<String, BigDecimal> e : disponibles.entrySet()) {
			BigDecimal exact = montant.multiply(e.getValue()).divide(total, MathContext.DECIMAL128);
			BigDecimal part = exact.setScale(2, RoundingMode.DOWN);
			parts.put(e.getKey(), part);
			restes.add(new Reste(e.getKey(), exact.subtract(part)));
			manque = manque.subtract(part);
		}
		restes.sort(Comparator.comparing(Reste::valeur).reversed());
		for (int i = 0; manque.signum() > 0; i++) {
			parts.merge(restes.get(i).support(), CENTIME, BigDecimal::add);
			manque = manque.subtract(CENTIME);
		}
		parts.values().removeIf(p -> p.signum() == 0);
		return parts;
	}

}
