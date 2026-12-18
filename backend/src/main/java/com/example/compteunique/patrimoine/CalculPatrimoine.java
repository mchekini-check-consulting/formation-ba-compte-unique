package com.example.compteunique.patrimoine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.example.compteunique.credit.CreditsCliente.StatutCredit;

/**
 * CU-358 et CU-364 : totaux et répartition d'un patrimoine, sans lecture de données. Montants en euros.
 *
 * <ul>
 * <li>Avoirs = compte courant + épargne + placements, l'argent en cours d'investissement compris.</li>
 * <li>Dettes = capital restant dû des crédits dont les fonds sont versés.</li>
 * <li>Patrimoine net = avoirs − dettes, négatif possible.</li>
 * <li>Une rubrique indisponible : ni totaux ni répartition, jamais de total faux.</li>
 * </ul>
 */
public final class CalculPatrimoine {

	private CalculPatrimoine() {
	}

	public record Totaux(BigDecimal avoirs, BigDecimal dettes, BigDecimal net) {
	}

	/** Part d'une catégorie dans les avoirs (crédits exclus), en % arrondi à l'unité. */
	public record Part(Categorie categorie, BigDecimal montant, int pourcentage) {
	}

	/** Montant compté d'une rubrique : avoirs (valeur + en cours) ou dettes (crédits dont les fonds sont versés). */
	static BigDecimal montant(Rubrique rubrique) {
		return rubrique.produits().stream().map(CalculPatrimoine::compte).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private static BigDecimal compte(Produit p) {
		if (p.type() == TypeProduit.CREDIT) {
			return StatutCredit.FONDS_VERSES.name().equals(p.statut()) ? p.montant() : BigDecimal.ZERO;
		}
		return p.enCoursInvestissement() == null ? p.montant() : p.montant().add(p.enCoursInvestissement());
	}

	/** Totaux, vides si une rubrique est indisponible. */
	static Totaux totaux(List<Rubrique> rubriques) {
		if (rubriques.stream().anyMatch(r -> !r.disponible())) {
			return null;
		}
		BigDecimal avoirs = BigDecimal.ZERO;
		BigDecimal dettes = BigDecimal.ZERO;
		for (Rubrique r : rubriques) {
			if (r.categorie() == Categorie.CREDITS) {
				dettes = dettes.add(montant(r));
			} else {
				avoirs = avoirs.add(montant(r));
			}
		}
		return new Totaux(avoirs, dettes, avoirs.subtract(dettes));
	}

	/**
	 * Répartition des avoirs, vide si une rubrique est indisponible ou sans avoir. Catégorie à 0 € absente ; pourcentages arrondis
	 * dont la somme fait 100 %, l'écart d'arrondi allant à la plus grande catégorie.
	 */
	static List<Part> repartition(List<Rubrique> rubriques) {
		if (rubriques.stream().anyMatch(r -> !r.disponible())) {
			return List.of();
		}
		List<Rubrique> avoirs = rubriques.stream().filter(r -> r.categorie() != Categorie.CREDITS)
				.filter(r -> montant(r).signum() > 0).toList();
		if (avoirs.isEmpty()) {
			return List.of();
		}
		BigDecimal total = avoirs.stream().map(CalculPatrimoine::montant).reduce(BigDecimal.ZERO, BigDecimal::add);
		List<Part> parts = new ArrayList<>();
		for (Rubrique r : avoirs) {
			BigDecimal m = montant(r);
			parts.add(new Part(r.categorie(), m,
					m.multiply(BigDecimal.valueOf(100)).divide(total, 0, RoundingMode.HALF_UP).intValue()));
		}
		int ecart = 100 - parts.stream().mapToInt(Part::pourcentage).sum();
		if (ecart != 0) {
			Part plusGrande = parts.stream().max(Comparator.comparing(Part::montant)).orElseThrow();
			parts.set(parts.indexOf(plusGrande),
					new Part(plusGrande.categorie(), plusGrande.montant(), plusGrande.pourcentage() + ecart));
		}
		return parts;
	}

}
