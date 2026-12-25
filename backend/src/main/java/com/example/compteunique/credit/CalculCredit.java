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
		BigDecimal horsAssurance = Arrondi.euros(mensualiteHorsAssurance(montant, dureeMois, tauxNominalPct));
		BigDecimal assurance = Arrondi.euros(montant.multiply(tauxAssurancePct)
				.divide(CENT.multiply(DOUZE), MathContext.DECIMAL64));
		BigDecimal mensualite = horsAssurance.add(assurance);
		BigDecimal totalDu = mensualite.multiply(BigDecimal.valueOf(dureeMois)).add(frais);
		return new Resultat(mensualite, horsAssurance, assurance, taeg(montant.subtract(frais), dureeMois, mensualite),
				totalDu.subtract(montant), totalDu);
	}

	/** pendant : mensualité payée pendant le décalage ; apres : ensuite, avec le TAEG et les coûts de toute la durée. */
	record ResultatDecale(BigDecimal pendant, Resultat apres) {
	}

	/**
	 * CU-605 : remboursement qui commence après decalageMois (plus de 0). Pendant le décalage, seuls les intérêts et
	 * l'assurance sont payés, comme si tout le prêt était versé le premier jour ; le TAEG tient compte des deux mensualités.
	 */
	static ResultatDecale decaler(BigDecimal montant, int decalageMois, int dureeMois, BigDecimal tauxNominalPct,
			BigDecimal tauxAssurancePct, BigDecimal frais) {
		Resultat sans = calculer(montant, dureeMois, tauxNominalPct, tauxAssurancePct, frais);
		BigDecimal pendant = Arrondi.euros(montant.multiply(tauxNominalPct)
				.divide(CENT.multiply(DOUZE), MathContext.DECIMAL64)).add(sans.assuranceMensuelle());
		BigDecimal totalDu = sans.montantTotalDu().add(pendant.multiply(BigDecimal.valueOf(decalageMois)));
		double interets = pendant.doubleValue();
		double mensualite = sans.mensualite().doubleValue();
		BigDecimal taeg = taeg(montant.subtract(frais).doubleValue(), interets * decalageMois + mensualite * dureeMois,
				i -> valeurActuelle(interets, i, decalageMois)
						+ valeurActuelle(mensualite, i, dureeMois) * Math.pow(1 + i, -decalageMois));
		return new ResultatDecale(pendant, new Resultat(sans.mensualite(), sans.mensualiteHorsAssurance(),
				sans.assuranceMensuelle(), taeg, totalDu.subtract(montant), totalDu));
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

	private static BigDecimal taeg(BigDecimal montant, int n, BigDecimal mensualite) {
		double paiement = mensualite.doubleValue();
		return taeg(montant.doubleValue(), paiement * n, i -> valeurActuelle(paiement, i, n));
	}

	/** TAEG en % : i mensuel trouvé par dichotomie (la valeur actuelle des mensualités baisse quand i monte). */
	private static BigDecimal taeg(double capital, double totalPaye, DoubleUnaryOperator valeurActuelle) {
		if (totalPaye <= capital) {
			return BigDecimal.ZERO.setScale(2);
		}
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
		return BigDecimal.valueOf((Math.pow(1 + i, 12) - 1) * 100).setScale(2, RoundingMode.HALF_UP);
	}

	private static double valeurActuelle(double paiement, double i, int n) {
		return paiement * (1 - Math.pow(1 + i, -n)) / i;
	}

}
