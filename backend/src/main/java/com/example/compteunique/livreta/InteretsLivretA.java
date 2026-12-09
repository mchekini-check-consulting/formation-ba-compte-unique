package com.example.compteunique.livreta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

// CU-37 : intérêts du Livret A selon la règle réglementaire des quinzaines. Une somme versée rapporte à partir du
// 1er ou du 16 qui suit le versement ; chaque quinzaine terminée rapporte solde x taux / 24. Les intérêts acquis
// depuis le 1er janvier sont versés (capitalisés) au 31 décembre.
final class InteretsLivretA {

	/** Nombre de quinzaines dans une année. */
	static final int QUINZAINES_PAR_AN = 24;

	private InteretsLivretA() {
	}

	/** Le 1er ou le 16 qui suit le jour donné (le 1er donne le 16, le 16 donne le 1er du mois suivant). */
	static LocalDate quinzaineSuivante(LocalDate jour) {
		return jour.getDayOfMonth() < 16 ? jour.withDayOfMonth(16) : jour.plusMonths(1).withDayOfMonth(1);
	}

	/**
	 * Intérêts acquis au jour donné depuis le 1er janvier, en centimes (arrondis au centime) : quinzaines terminées
	 * depuis le début des intérêts du dernier mouvement, pour un solde inchangé depuis ce mouvement.
	 */
	static long acquisCentimes(long soldeCentimes, double tauxPct, LocalDate jourDuMouvement, LocalDate aujourdhui) {
		LocalDate premierJanvier = aujourdhui.withDayOfYear(1);
		LocalDate debut = quinzaineSuivante(jourDuMouvement);
		if (debut.isBefore(premierJanvier)) {
			debut = premierJanvier;
		}
		long quinzaines = 0;
		for (LocalDate quinzaine = debut; !quinzaineSuivante(quinzaine).isAfter(aujourdhui);
				quinzaine = quinzaineSuivante(quinzaine)) {
			quinzaines++;
		}
		return BigDecimal.valueOf(soldeCentimes).multiply(BigDecimal.valueOf(tauxPct))
				.multiply(BigDecimal.valueOf(quinzaines))
				.divide(BigDecimal.valueOf(100L * QUINZAINES_PAR_AN), 0, RoundingMode.HALF_UP).longValueExact();
	}

}
