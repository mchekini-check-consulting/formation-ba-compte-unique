package com.example.compteunique.virement;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Set;

import com.example.compteunique.datemetier.DateMetier;

/**
 * CU-707 : délai de réponse du conseiller, en jours ouvrés, avec les 11 jours fériés légaux. Vendredi 10 h + 2 jours =
 * mardi 10 h, heure de Paris. Le calcul du Livret A (sans jours fériés) n'est pas modifié.
 */
final class JoursOuvresConseiller {

	private static final Set<MonthDay> FERIES_FIXES = Set.of(MonthDay.of(1, 1), MonthDay.of(5, 1), MonthDay.of(5, 8),
			MonthDay.of(7, 14), MonthDay.of(8, 15), MonthDay.of(11, 1), MonthDay.of(11, 11), MonthDay.of(12, 25));
	/** Lundi de Pâques, Ascension et lundi de Pentecôte, en jours après le dimanche de Pâques. */
	private static final Set<Long> APRES_PAQUES = Set.of(1L, 39L, 50L);

	private JoursOuvresConseiller() {
	}

	static OffsetDateTime ajouter(OffsetDateTime depuis, int joursOuvres) {
		ZonedDateTime date = depuis.atZoneSameInstant(DateMetier.PARIS);
		int restants = joursOuvres;
		while (restants > 0) {
			date = date.plusDays(1);
			if (ouvre(date.toLocalDate())) {
				restants--;
			}
		}
		return date.toOffsetDateTime();
	}

	static boolean ouvre(LocalDate jour) {
		return !DayOfWeek.SATURDAY.equals(jour.getDayOfWeek()) && !DayOfWeek.SUNDAY.equals(jour.getDayOfWeek())
				&& !FERIES_FIXES.contains(MonthDay.from(jour))
				&& !APRES_PAQUES.contains(jour.toEpochDay() - paques(jour.getYear()).toEpochDay());
	}

	/** Dimanche de Pâques, calendrier grégorien (algorithme de Meeus). */
	static LocalDate paques(int annee) {
		int a = annee % 19;
		int b = annee / 100;
		int c = annee % 100;
		int h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30;
		int l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7;
		int m = (a + 11 * h + 22 * l) / 451;
		int total = h + l - 7 * m + 114;
		return LocalDate.of(annee, total / 31, total % 31 + 1);
	}

}
