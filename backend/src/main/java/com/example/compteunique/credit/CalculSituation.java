package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import com.example.compteunique.arrondi.Arrondi;

/** CU-602 : revenus comptés, charges comptées et taux d'effort d'un projet immobilier, sans état ni accès à la base. */
final class CalculSituation {

	static final int ANNEES_PRIMES = 2;
	static final int ANNEES_INDEPENDANT = 3;

	private static final BigDecimal CENT = new BigDecimal("100");

	private CalculSituation() {
	}

	/** Montants mensuels. mensualite : vide si le prêt n'est pas calculable ; partLoyersPct : vide sans barème. */
	record Entree(List<BigDecimal> salaires, List<BigDecimal> primes, List<BigDecimal> independant, BigDecimal pensionsRecues,
			BigDecimal loyersRecus, BigDecimal partLoyersPct, BigDecimal pensionVersee, List<BigDecimal> creditsComptes,
			BigDecimal loyerCompte, BigDecimal mensualite) {
	}

	/**
	 * Primes et activité indépendante : moyennes mensuelles ; « À étudier » s'il manque des années (elles comptent quand
	 * même). loyersComptes et revenus : vides si la part des loyers comptée n'est pas connue. tauxEffortPct : vide,
	 * « À calculer ».
	 */
	public record Calcul(BigDecimal salaires, BigDecimal primes, boolean primesAEtudier, BigDecimal independant,
			boolean independantAEtudier, BigDecimal pensionsRecues, BigDecimal loyersRecus, BigDecimal loyersComptes,
			BigDecimal partLoyersPct, BigDecimal pensionVersee, BigDecimal revenus, BigDecimal mensualite, BigDecimal credits,
			BigDecimal loyer, BigDecimal tauxEffortPct) {
	}

	static Calcul calculer(Entree e) {
		BigDecimal salaires = somme(e.salaires());
		BigDecimal primes = moyenneMensuelle(e.primes());
		BigDecimal independant = moyenneMensuelle(e.independant());
		BigDecimal pensions = zero(e.pensionsRecues());
		BigDecimal loyers = zero(e.loyersRecus());
		BigDecimal loyersComptes = loyers.signum() == 0 ? loyers
				: e.partLoyersPct() == null ? null : Arrondi.euros(loyers.multiply(e.partLoyersPct()), CENT);
		BigDecimal versee = zero(e.pensionVersee());
		BigDecimal revenus = loyersComptes == null ? null
				: somme(List.of(salaires, primes, independant, pensions, loyersComptes)).subtract(versee);
		BigDecimal credits = somme(e.creditsComptes());
		BigDecimal loyer = zero(e.loyerCompte());
		BigDecimal effort = e.mensualite() == null ? null
				: CalculCredit.tauxEndettement(revenus, credits.add(loyer), e.mensualite());
		return new Calcul(salaires, primes, incomplet(e.primes(), ANNEES_PRIMES), independant,
				incomplet(e.independant(), ANNEES_INDEPENDANT), pensions, loyers, loyersComptes, e.partLoyersPct(), versee,
				revenus, e.mensualite(), credits, loyer, effort);
	}

	/** Moyenne des années déclarées, ramenée au mois. */
	static BigDecimal moyenneMensuelle(List<BigDecimal> annees) {
		return annees.isEmpty() ? zero(null) : Arrondi.euros(somme(annees), BigDecimal.valueOf(annees.size() * 12L));
	}

	private static boolean incomplet(List<BigDecimal> annees, int attendues) {
		return !annees.isEmpty() && annees.size() < attendues;
	}

	private static BigDecimal somme(List<BigDecimal> montants) {
		return Arrondi.euros(montants.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add));
	}

	private static BigDecimal zero(BigDecimal montant) {
		return Arrondi.euros(montant == null ? BigDecimal.ZERO : montant);
	}

}
