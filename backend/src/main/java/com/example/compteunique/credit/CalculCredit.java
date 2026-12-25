package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.function.DoubleUnaryOperator;

import com.example.compteunique.arrondi.Arrondi;

/**
 * CU-355 : calculs d'un crédit amortissable à mensualités constantes, sans état.
 * <ul>
 * <li>Mensualité hors assurance : C × t / (1 − (1 + t)^−n), t = taux nominal annuel / 12.</li>
 * <li>Assurance emprunteur : C × taux d'assurance annuel / 12 par mois, sur le capital emprunté.</li>
 * <li>TAEG : taux actuariel annuel (1 + i)^12 − 1, où i égalise le montant emprunté et les mensualités
 * (assurance comprise) actualisées. Prêt immobilier (CU-589) : les frais de dossier et de garantie sont retirés du
 * montant reçu ; sans frais, le calcul est exactement celui du crédit à la consommation.</li>
 * <li>Taux d'endettement (formule de CU-367) : (loyer ou mensualité immobilière + crédits en cours + nouvelle
 * mensualité) / revenus nets mensuels.</li>
 * </ul>
 */
final class CalculCredit {

	private static final BigDecimal DOUZE = BigDecimal.valueOf(12);
	private static final BigDecimal CENT = BigDecimal.valueOf(100);

	private CalculCredit() {
	}

	/** Résultat chiffré, montants au centime, taux en % à deux décimales. */
	record Resultat(BigDecimal mensualite, BigDecimal mensualiteHorsAssurance, BigDecimal assuranceMensuelle,
			BigDecimal taegPct, BigDecimal coutTotal, BigDecimal montantTotalDu) {
	}

	static Resultat calculer(BigDecimal montant, int dureeMois, BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct) {
		return calculer(montant, dureeMois, tauxNominalPct, tauxAssurancePct, BigDecimal.ZERO);
	}

	/** Avec des frais payés au départ (dossier, garantie), compris dans le TAEG et dans le coût total. */
	static Resultat calculer(BigDecimal montant, int dureeMois, BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct,
			BigDecimal frais) {
		return decaler(montant, 0, dureeMois, tauxNominalPct, assuranceMensuelle(montant, tauxAssurancePct), frais).apres();
	}

	/** Assurance d'un mois pour un tarif annuel sur le montant emprunté. */
	static BigDecimal assuranceMensuelle(BigDecimal montant, BigDecimal tauxAssurancePct) {
		return Arrondi.euros(montant.multiply(tauxAssurancePct).divide(CENT.multiply(DOUZE), MathContext.DECIMAL64));
	}

	/** pendant : mensualité payée pendant le décalage ; apres : ensuite, avec le TAEG et les coûts de toute la durée. */
	record ResultatDecale(BigDecimal pendant, Resultat apres) {
	}

	/**
	 * CU-605 : remboursement qui commence après decalageMois, 0 sans décalage. Pendant le décalage, seuls les intérêts et
	 * l'assurance sont payés, comme si tout le prêt était versé le premier jour ; le TAEG tient compte des deux mensualités.
	 * CU-606 : assurance en euros par mois, quel que soit l'assureur.
	 */
	static ResultatDecale decaler(BigDecimal montant, int decalageMois, int dureeMois, BigDecimal tauxNominalPct,
			BigDecimal assurance, BigDecimal frais) {
		BigDecimal horsAssurance = Arrondi.euros(mensualiteHorsAssurance(montant, dureeMois, tauxNominalPct));
		BigDecimal mensualite = horsAssurance.add(assurance);
		BigDecimal pendant = interets(montant, tauxNominalPct).add(assurance);
		BigDecimal totalDu = mensualite.multiply(BigDecimal.valueOf(dureeMois)).add(frais)
				.add(pendant.multiply(BigDecimal.valueOf(decalageMois)));
		double taeg = taeg(montant.subtract(frais), decalageMois, pendant, dureeMois, mensualite);
		return new ResultatDecale(pendant, new Resultat(mensualite, horsAssurance, assurance, arrondi(taeg),
				totalDu.subtract(montant), totalDu));
	}

	/** CU-606 : TAEG avec l'assurance moins TAEG sans elle, arrondi seulement à la fin. */
	static BigDecimal tauxAnnuelAssurance(BigDecimal montant, int decalageMois, int dureeMois, BigDecimal tauxNominalPct,
			BigDecimal assurance, BigDecimal frais) {
		BigDecimal recu = montant.subtract(frais);
		BigDecimal pendant = interets(montant, tauxNominalPct);
		BigDecimal mensualite = Arrondi.euros(mensualiteHorsAssurance(montant, dureeMois, tauxNominalPct));
		return arrondi(taeg(recu, decalageMois, pendant.add(assurance), dureeMois, mensualite.add(assurance))
				- taeg(recu, decalageMois, pendant, dureeMois, mensualite));
	}

	private static BigDecimal interets(BigDecimal montant, BigDecimal tauxNominalPct) {
		return Arrondi.euros(montant.multiply(tauxNominalPct).divide(CENT.multiply(DOUZE), MathContext.DECIMAL64));
	}

	/** Taux d'endettement en %, ou null si les revenus ne sont pas positifs. */
	static BigDecimal tauxEndettement(BigDecimal revenusNets, BigDecimal chargesMensuelles, BigDecimal mensualite) {
		if (revenusNets == null || revenusNets.signum() <= 0) {
			return null;
		}
		return chargesMensuelles.add(mensualite).multiply(CENT).divide(revenusNets, 2, RoundingMode.HALF_UP);
	}

	private static BigDecimal mensualiteHorsAssurance(BigDecimal montant, int n, BigDecimal tauxNominalPct) {
		if (tauxNominalPct.signum() == 0) {
			return montant.divide(BigDecimal.valueOf(n), MathContext.DECIMAL64);
		}
		double t = tauxNominalPct.doubleValue() / 100 / 12;
		return BigDecimal.valueOf(montant.doubleValue() * t / (1 - Math.pow(1 + t, -n)));
	}

	/** TAEG en %, pas encore arrondi : i mensuel trouvé par dichotomie (la valeur actuelle des mensualités baisse quand i monte). */
	private static double taeg(BigDecimal recu, int decalageMois, BigDecimal pendant, int dureeMois, BigDecimal ensuite) {
		double capital = recu.doubleValue();
		double interets = pendant.doubleValue();
		double mensualite = ensuite.doubleValue();
		if (interets * decalageMois + mensualite * dureeMois <= capital) {
			return 0;
		}
		DoubleUnaryOperator valeurActuelle = i -> valeurActuelle(interets, i, decalageMois)
				+ valeurActuelle(mensualite, i, dureeMois) * Math.pow(1 + i, -decalageMois);
		double bas = 0;
		double haut = 1;
		for (int k = 0; k < 200; k++) {
			double milieu = (bas + haut) / 2;
			if (valeurActuelle.applyAsDouble(milieu) > capital) {
				bas = milieu;
			} else {
				haut = milieu;
			}
		}
		double i = (bas + haut) / 2;
		return (Math.pow(1 + i, 12) - 1) * 100;
	}

	private static BigDecimal arrondi(double pourcentage) {
		return BigDecimal.valueOf(pourcentage).setScale(2, RoundingMode.HALF_UP);
	}

	private static double valeurActuelle(double paiement, double i, int n) {
		return paiement * (1 - Math.pow(1 + i, -n)) / i;
	}

}
