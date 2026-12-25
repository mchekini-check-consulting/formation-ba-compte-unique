package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.credit.SimulateurImmobilier.Garantie;

/**
 * CU-589 : calculs d'un prêt immobilier avec les barèmes en vigueur (CU-584), sans état ni accès à la base. Un prêt est
 * proposé si son montant est dans les limites et si son TAEG, à deux décimales, ne dépasse pas le taux d'usure de sa
 * durée.
 */
final class PretImmobilier {

	static final BigDecimal MONTANT_MIN = new BigDecimal("50000");
	static final BigDecimal MONTANT_MAX = new BigDecimal("1500000");
	static final int DUREE_MIN = 10;
	static final int DUREE_MAX = 25;

	/** Barèmes lus par le simulateur, toutes durées de 10 à 25 ans comprises. */
	static final List<TypeBareme> TYPES = List.of(TypeBareme.USURE_IMMO_10_A_20_ANS, TypeBareme.USURE_IMMO_20_ANS_ET_PLUS,
			TypeBareme.TAUX_IMMO_10_A_15_ANS, TypeBareme.TAUX_IMMO_15_A_20_ANS, TypeBareme.TAUX_IMMO_20_A_25_ANS,
			TypeBareme.ASSURANCE_IMMO, TypeBareme.FRAIS_DOSSIER_IMMO, TypeBareme.GARANTIE_IMMO,
			TypeBareme.CAUTION_PART_RENDUE, TypeBareme.HYPOTHEQUE_ANCIEN_SANS_TRAVAUX, TypeBareme.HYPOTHEQUE_AUTRES_CAS);

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final BigDecimal MILLE = new BigDecimal("1000");

	private final Map<TypeBareme, BigDecimal> baremes;
	private final Garantie garantie;
	private final boolean ancienSansTravaux;
	/** CU-606 : assurance choisie, en euros par mois ; vide : celle de la banque, au tarif du jour. */
	private final BigDecimal assuranceMensuelle;

	/** Toutes les durées et solutions sont calculées avec cette garantie. */
	PretImmobilier(Map<TypeBareme, BigDecimal> baremes, Garantie garantie, boolean ancienSansTravaux) {
		this(baremes, garantie, ancienSansTravaux, null);
	}

	private PretImmobilier(Map<TypeBareme, BigDecimal> baremes, Garantie garantie, boolean ancienSansTravaux,
			BigDecimal assuranceMensuelle) {
		this.baremes = baremes;
		this.garantie = garantie;
		this.ancienSansTravaux = ancienSansTravaux;
		this.assuranceMensuelle = assuranceMensuelle;
	}

	/** CU-606 : le même prêt avec une autre assurance, au même coût par mois pour toutes les durées. */
	PretImmobilier avecAssurance(BigDecimal mensuelle) {
		return new PretImmobilier(baremes, garantie, ancienSansTravaux, mensuelle);
	}

	BigDecimal tarifAssuranceBanque() {
		return taux(TypeBareme.ASSURANCE_IMMO);
	}

	/** CU-590 : le même projet avec une autre garantie. */
	PretImmobilier avec(Garantie autre) {
		return new PretImmobilier(baremes, autre, ancienSansTravaux, assuranceMensuelle);
	}

	/** Part qui peut être rendue à la fin du prêt : jamais garantie, jamais déduite du TAEG. */
	BigDecimal partRendue(BigDecimal montant) {
		return garantie == Garantie.CAUTION
				? Arrondi.euros(montant.multiply(baremes.get(TypeBareme.CAUTION_PART_RENDUE)), CENT) : Arrondi.euros(BigDecimal.ZERO);
	}

	private TypeBareme baremeGarantie() {
		if (garantie == Garantie.CAUTION) {
			return TypeBareme.GARANTIE_IMMO;
		}
		return ancienSansTravaux ? TypeBareme.HYPOTHEQUE_ANCIEN_SANS_TRAVAUX : TypeBareme.HYPOTHEQUE_AUTRES_CAS;
	}

	/** Prêt chiffré ; propose : montant dans les limites et TAEG inférieur ou égal au taux d'usure. */
	record Offre(BigDecimal montant, int dureeAns, BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct,
			BigDecimal tauxUsurePct, BigDecimal fraisDossier, BigDecimal fraisGarantie, CalculCredit.Resultat calcul) {

		boolean proposee() {
			return montant.compareTo(MONTANT_MIN) >= 0 && montant.compareTo(MONTANT_MAX) <= 0
					&& calcul.taegPct().compareTo(tauxUsurePct) <= 0;
		}

		BigDecimal coutInterets() {
			return fois(calcul.mensualiteHorsAssurance()).subtract(montant);
		}

		BigDecimal coutAssurance() {
			return fois(calcul.assuranceMensuelle());
		}

		private BigDecimal fois(BigDecimal mensualite) {
			return mensualite.multiply(BigDecimal.valueOf(dureeAns * 12L));
		}

	}

	/** Revenus et charges mensuels retenus pour le taux d'effort. */
	record Budget(BigDecimal revenus, BigDecimal charges, BigDecimal seuilPct) {

		BigDecimal effort(Offre offre) {
			return CalculCredit.tauxEndettement(revenus, charges, offre.calcul().mensualite());
		}

		/** À 35 % exactement, le seuil n'est pas dépassé. */
		boolean depasse(Offre offre) {
			return effort(offre).compareTo(seuilPct) > 0;
		}

	}

	Offre calculer(BigDecimal montant, int dureeAns) {
		BigDecimal taux = taux(TypeBareme.tauxImmo(dureeAns));
		BigDecimal assurance = taux(TypeBareme.ASSURANCE_IMMO);
		BigDecimal dossier = Arrondi.euros(baremes.get(TypeBareme.FRAIS_DOSSIER_IMMO));
		BigDecimal coutGarantie = Arrondi.euros(montant.multiply(baremes.get(baremeGarantie())), CENT);
		return new Offre(montant, dureeAns, taux, assurance, taux(TypeBareme.usureImmo(dureeAns)), dossier,
				coutGarantie, CalculCredit.calculer(montant, dureeAns * 12, taux, assurance, dossier.add(coutGarantie)));
	}

	/**
	 * CU-605 : prêt du plan de financement. mensualitePendant : vide sans décalage. calcul : mensualité après le décalage,
	 * TAEG et coût de toute la durée.
	 */
	record Financement(int dureeAns, int decalageMois, BigDecimal tauxNominalPct, BigDecimal garantiePct,
			 BigDecimal tauxUsurePct, BigDecimal fraisDossier, BigDecimal fraisGarantie,
			BigDecimal mensualitePendant, CalculCredit.Resultat calcul) {

		boolean depasseUsure() {
			return calcul.taegPct().compareTo(tauxUsurePct) > 0;
		}

	}

	/**
	 * Taux du prêt et taux d'usure de la durée totale, décalage compris. Provisoire (PO, 25/12/2026) : au-delà de 25 ans, le
	 * taux de la banque est celui de 20 à 25 ans. Sans décalage et avec
	 * l'assurance de la banque, le résultat est exactement celui de {@link #calculer}.
	 */
	Financement financer(BigDecimal montant, int dureeAns, int decalageMois) {
		Offre sans = calculer(montant, dureeAns);
		int totalMois = dureeAns * 12 + decalageMois;
		// Une année commencée compte pour la tranche du taux de la banque ; l'usure change à 20 ans exactement.
		BigDecimal taux = taux(TypeBareme.tauxImmo(Math.min(DUREE_MAX, Math.ceilDiv(totalMois, 12))));
		var decale = CalculCredit.decaler(montant, decalageMois, dureeAns * 12, taux,
				assuranceMensuelle == null ? sans.calcul().assuranceMensuelle() : assuranceMensuelle,
				sans.fraisDossier().add(sans.fraisGarantie()));
		return new Financement(dureeAns, decalageMois, taux, taux(baremeGarantie()),
				taux(TypeBareme.usureImmo(totalMois / 12)), sans.fraisDossier(), sans.fraisGarantie(),
				decalageMois == 0 ? null : decale.pendant(), decale.apres());
	}

	/** Toutes les durées proposées pour ce montant. */
	List<Integer> dureesPossibles(BigDecimal montant) {
		return durees(DUREE_MIN, d -> calculer(montant, d).proposee());
	}

	/** Durées plus longues qui ramènent le taux d'effort sous le seuil avec un prêt proposé. */
	List<Integer> dureesPourLeSeuil(Offre offre, Budget budget) {
		return durees(offre.dureeAns() + 1, d -> {
			Offre autre = calculer(offre.montant(), d);
			return autre.proposee() && !budget.depasse(autre);
		});
	}

	/**
	 * Apport à ajouter, au millier d'euros supérieur, pour revenir au seuil sans changer la durée ; null si le prêt
	 * restant n'est pas proposé (trop petit, ou TAEG au-dessus du taux d'usure).
	 */
	BigDecimal apportPourLeSeuil(Offre offre, Budget budget) {
		BigDecimal mensualiteMax = budget.revenus().multiply(budget.seuilPct()).divide(CENT).subtract(budget.charges());
		if (mensualiteMax.signum() <= 0) {
			return null;
		}
		BigDecimal montantMax = offre.montant().multiply(mensualiteMax).divide(offre.calcul().mensualite(), 2,
				RoundingMode.DOWN);
		BigDecimal enPlus = offre.montant().subtract(montantMax).divide(MILLE, 0, RoundingMode.CEILING).max(BigDecimal.ONE)
				.multiply(MILLE);
		Offre reduite = calculer(offre.montant().subtract(enPlus).max(BigDecimal.ONE), offre.dureeAns());
		return reduite.proposee() && !budget.depasse(reduite) ? enPlus : null;
	}

	/** « 15 ans, ou de 20 à 25 ans ». */
	static String enTexte(List<Integer> durees) {
		List<int[]> plages = new ArrayList<>();
		for (int d : durees) {
			if (!plages.isEmpty() && plages.getLast()[1] == d - 1) {
				plages.getLast()[1] = d;
			} else {
				plages.add(new int[] { d, d });
			}
		}
		List<String> textes = plages.stream()
				.map(p -> p[0] == p[1] ? p[0] + " ans" : "de " + p[0] + " à " + p[1] + " ans").toList();
		if (textes.size() < 2) {
			return textes.stream().collect(Collectors.joining());
		}
		return String.join(", ", textes.subList(0, textes.size() - 1)) + ", ou " + textes.getLast();
	}

	private static List<Integer> durees(int debut, IntPredicate retenue) {
		return IntStream.rangeClosed(debut, DUREE_MAX).filter(retenue).boxed().toList();
	}

	private BigDecimal taux(TypeBareme type) {
		return baremes.get(type).setScale(2, RoundingMode.HALF_UP);
	}

}
