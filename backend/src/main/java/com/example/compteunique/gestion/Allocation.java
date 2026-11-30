package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles.SupportEligible;

/**
 * CU-314 / CU-338 : allocation cible de la gestion pilotée, calculée sur les supports éligibles au produit et au profil
 * de gestion (CU-412). Trois poches :
 * <ul>
 * <li>non coté : la part minimale de non coté (grille PER par horizon, quota AV), sur les supports non cotés ;</li>
 * <li>faible risque (PER) : la part minimale d'actifs de niveau de risque 3 ou moins, sur les supports cotés ;</li>
 * <li>le reste, sur les supports cotés de niveau 4 et plus (à défaut, sur ceux de faible risque).</li>
 * </ul>
 * Chaque poche est partagée à parts égales entre ses supports. Sur un versement, les poches minimales sont arrondies
 * au centime supérieur : la part minimale est toujours respectée (au moins 80 € de non coté sur 1 000 € à 8 %).
 * <p>
 * Décisions PO du 30/11/2026 : le fonds en euros est un support comme les autres si la grille lui donne une part ; le
 * partage d'un montant arrondit chaque ligne vers le bas et ajoute les centimes restants à la ligne du fonds en euros si
 * elle existe, sinon à la ligne au montant le plus élevé. Le total est toujours exactement le montant versé.
 */
public final class Allocation {

	static final int NIVEAU_FAIBLE_RISQUE_MAX = 3;

	private static final BigDecimal CENT = new BigDecimal("100");

	/** Un support de l'allocation et sa part, en %. Niveau de risque vide pour le fonds en euros (PO, 30/11/2026). */
	public record Ligne(String codeIsin, String nom, String categorie, Integer niveauRisque, boolean nonCote,
			BigDecimal partPct) {
	}

	/** Un montant à verser sur un support. */
	public record Montant(String codeIsin, BigDecimal montant) {
	}

	/** Nature d'une poche, dans l'ordre du calcul. */
	private enum Nature {
		NON_COTE, FONDS_EUROS, FAIBLE_RISQUE, RESTE
	}

	private record Poche(Nature nature, BigDecimal partPct, List<SupportEligible> supports) {

		/** Part minimale : arrondie au centime supérieur, ses centimes y restent. */
		boolean minimale() {
			return nature == Nature.NON_COTE || nature == Nature.FAIBLE_RISQUE;
		}

	}

	private static final SupportEligible FONDS = new SupportEligible(FondsEuros.CODE, "Fonds en euros", "Fonds en euros",
			0, BigDecimal.ZERO, null, null, false, null, null);

	private final List<Poche> poches;
	/** Part minimale d'actifs à faible risque, fonds en euros compris (PO du 30/11/2026, à confirmer par la conformité). */
	private final BigDecimal minFaibleRisquePct;

	private Allocation(List<Poche> poches, BigDecimal minFaibleRisquePct) {
		this.poches = poches;
		this.minFaibleRisquePct = minFaibleRisquePct;
	}

	/** Allocation sur les supports éligibles ; refusée si une part minimale n'a aucun support pour la recevoir. */
	public static Allocation calculer(List<SupportEligible> eligibles, BigDecimal partMinNonCotePct,
			BigDecimal partMinFaibleRisquePct) {
		return calculer(eligibles, partMinNonCotePct, partMinFaibleRisquePct, BigDecimal.ZERO);
	}

	/** Allocation avec une part de fonds en euros (0 : le fonds en euros n'en fait pas partie). */
	public static Allocation calculer(List<SupportEligible> eligibles, BigDecimal partMinNonCotePct,
			BigDecimal partMinFaibleRisquePct, BigDecimal partFondsEurosPct) {
		List<SupportEligible> nonCotes = eligibles.stream().filter(SupportEligible::nonCote).toList();
		List<SupportEligible> faibleRisque = eligibles.stream()
				.filter(s -> !s.nonCote() && s.niveauRisque() <= NIVEAU_FAIBLE_RISQUE_MAX).toList();
		List<SupportEligible> autres = eligibles.stream()
				.filter(s -> !s.nonCote() && s.niveauRisque() > NIVEAU_FAIBLE_RISQUE_MAX).toList();
		List<Poche> poches = new ArrayList<>();
		ajouterMinimale(poches, Nature.NON_COTE, partMinNonCotePct, nonCotes, "non coté");
		if (partFondsEurosPct.signum() > 0) {
			poches.add(new Poche(Nature.FONDS_EUROS, partFondsEurosPct, List.of(FONDS)));
		}
		// PO du 30/11/2026 : le fonds en euros compte dans le minimum à faible risque (PER-24B, CU-375).
		BigDecimal faibleRisqueEnUc = partMinFaibleRisquePct.subtract(partFondsEurosPct).max(BigDecimal.ZERO);
		ajouterMinimale(poches, Nature.FAIBLE_RISQUE, faibleRisqueEnUc, faibleRisque, "à faible risque");
		BigDecimal reste = CENT.subtract(partMinNonCotePct).subtract(partFondsEurosPct).subtract(faibleRisqueEnUc);
		if (reste.signum() > 0) {
			List<SupportEligible> pourLeReste = !autres.isEmpty() ? autres
					: !faibleRisque.isEmpty() ? faibleRisque : nonCotes;
			if (pourLeReste.isEmpty()) {
				throw new AllocationImpossible("Aucun support n'est disponible pour cette gestion pilotée.");
			}
			poches.add(new Poche(Nature.RESTE, reste, pourLeReste));
		}
		return new Allocation(poches, partMinFaibleRisquePct);
	}

	private static void ajouterMinimale(List<Poche> poches, Nature poche, BigDecimal part,
			List<SupportEligible> supports, String nature) {
		if (part.signum() <= 0) {
			return;
		}
		if (supports.isEmpty()) {
			throw new AllocationImpossible("Aucun support " + nature + " n'est disponible pour respecter la part "
					+ "minimale de " + part.stripTrailingZeros().toPlainString() + " %.");
		}
		poches.add(new Poche(poche, part, supports));
	}

	/** Vrai si la grille donne une part au fonds en euros. */
	public boolean contientFondsEuros() {
		return poches.stream().anyMatch(poche -> poche.nature() == Nature.FONDS_EUROS);
	}

	/** Les supports et leur part, en % (deux décimales, total 100). */
	public List<Ligne> lignes() {
		Map<String, Ligne> parSupport = new LinkedHashMap<>();
		for (Poche poche : poches) {
			List<BigDecimal> parts = partager(poche.partPct(), poche.supports().size());
			for (int i = 0; i < parts.size(); i++) {
				SupportEligible s = poche.supports().get(i);
				BigDecimal part = parts.get(i);
				parSupport.merge(s.codeIsin(),
						new Ligne(s.codeIsin(), s.nom(), s.categorie(),
								FondsEuros.est(s.codeIsin()) ? null : s.niveauRisque(), s.nonCote(), part),
						(a, b) -> new Ligne(a.codeIsin(), a.nom(), a.categorie(), a.niveauRisque(), a.nonCote(),
								a.partPct().add(b.partPct())));
			}
		}
		return List.copyOf(parSupport.values());
	}

	/**
	 * Répartition d'un versement en euros (PO du 30/11/2026) : les parts minimales au centime supérieur, les autres lignes
	 * vers le bas, puis les centimes restants au fonds en euros s'il est dans la répartition, sinon à la ligne la plus
	 * élevée.
	 */
	public List<Montant> repartir(BigDecimal montant) {
		List<BigDecimal> parPoche = new ArrayList<>();
		BigDecimal attribue = BigDecimal.ZERO;
		BigDecimal fonds = BigDecimal.ZERO;
		for (Poche poche : poches) {
			BigDecimal partEuros = switch (poche.nature()) {
				case NON_COTE -> arrondir(montant, poche.partPct(), RoundingMode.CEILING);
				case FONDS_EUROS -> {
					fonds = arrondir(montant, poche.partPct(), RoundingMode.DOWN);
					if (poche.partPct().compareTo(minFaibleRisquePct) >= 0) {
						fonds = fonds.max(arrondir(montant, minFaibleRisquePct, RoundingMode.CEILING));
					}
					yield fonds;
				}
				case FAIBLE_RISQUE -> arrondir(montant, minFaibleRisquePct, RoundingMode.CEILING).subtract(fonds);
				case RESTE -> BigDecimal.ZERO;
			};
			parPoche.add(partEuros);
			attribue = attribue.add(partEuros);
		}
		BigDecimal reste = montant.subtract(attribue);
		int derniere = poches.size() - 1;
		if (reste.signum() > 0 && !poches.get(derniere).minimale()) {
			parPoche.set(derniere, parPoche.get(derniere).add(reste));
		}
		// Arrondis cumulés au-delà du montant (parts minimales à 100 %) : les dernières poches rendent l'excédent.
		BigDecimal excedent = reste.negate().max(BigDecimal.ZERO);
		for (int p = derniere; p >= 0 && excedent.signum() > 0; p--) {
			BigDecimal rendu = parPoche.get(p).min(excedent);
			parPoche.set(p, parPoche.get(p).subtract(rendu));
			excedent = excedent.subtract(rendu);
		}
		Map<String, BigDecimal> parSupport = new LinkedHashMap<>();
		BigDecimal centimes = BigDecimal.ZERO;
		for (int p = 0; p < poches.size(); p++) {
			List<SupportEligible> supports = poches.get(p).supports();
			BigDecimal ligne = parPoche.get(p).divide(BigDecimal.valueOf(supports.size()), 2, RoundingMode.DOWN);
			supports.forEach(s -> parSupport.merge(s.codeIsin(), ligne, BigDecimal::add));
			BigDecimal restants = parPoche.get(p).subtract(ligne.multiply(BigDecimal.valueOf(supports.size())));
			if (poches.get(p).minimale()) {
				// Les centimes d'une part minimale y restent : le quota (AV-07, centime supérieur) est respecté.
				parSupport.merge(supports.get(0).codeIsin(), restants, BigDecimal::add);
			} else {
				centimes = centimes.add(restants);
			}
		}
		if (centimes.signum() > 0) {
			parSupport.merge(ligneDesCentimes(parSupport), centimes, BigDecimal::add);
		}
		return parSupport.entrySet().stream().filter(e -> e.getValue().signum() > 0)
				.map(e -> new Montant(e.getKey(), e.getValue())).toList();
	}

	private static BigDecimal arrondir(BigDecimal montant, BigDecimal pct, RoundingMode mode) {
		return montant.multiply(pct).divide(CENT, 2, mode);
	}

	/** Ligne qui reçoit les centimes restants : le fonds en euros, sinon le montant le plus élevé (la première). */
	private static String ligneDesCentimes(Map<String, BigDecimal> parSupport) {
		if (parSupport.containsKey(FondsEuros.CODE)) {
			return FondsEuros.CODE;
		}
		String plusElevee = null;
		for (Map.Entry<String, BigDecimal> ligne : parSupport.entrySet()) {
			if (plusElevee == null || ligne.getValue().compareTo(parSupport.get(plusElevee)) > 0) {
				plusElevee = ligne.getKey();
			}
		}
		return plusElevee;
	}

	/** Partage d'un pourcentage à parts égales, au centième près ; le dernier reçoit le reste de l'arrondi. */
	private static List<BigDecimal> partager(BigDecimal total, int nombre) {
		BigDecimal part = total.divide(BigDecimal.valueOf(nombre), 2, RoundingMode.DOWN);
		List<BigDecimal> parts = new ArrayList<>();
		for (int i = 0; i < nombre - 1; i++) {
			parts.add(part);
		}
		parts.add(total.subtract(part.multiply(BigDecimal.valueOf(nombre - 1L))).setScale(2, Arrondi.MODE));
		return parts;
	}

	/** Une part minimale ne peut être placée faute de support (catalogue vide ou incomplet). */
	public static class AllocationImpossible extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public AllocationImpossible(String message) {
			super(message);
		}

	}

}
