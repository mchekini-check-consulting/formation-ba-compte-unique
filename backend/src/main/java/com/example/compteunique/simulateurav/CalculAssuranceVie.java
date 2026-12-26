package com.example.compteunique.simulateurav;

import java.util.ArrayList;
import java.util.List;

/**
 * CU-548 (AV-18) : moteur de projection d'une assurance vie, pur et sans état, réutilisable par les simulateurs suivants
 * (AV-20 à AV-23, AV-11). Calcul mois par mois (BA, 17/12/2026) :
 * <ul>
 * <li>chaque versement, en début de mois, est réparti entre fonds en euros et unités de compte ; le versement initial
 * et le premier versement programmé tombent le premier mois ;</li>
 * <li>CU-708 : les frais sur versement sont retirés de chaque versement avant son investissement ;</li>
 * <li>chaque part croît au taux mensuel (1 + rendement)^(1/12) × (1 − frais)^(1/12) : sur une année pleine,
 * (1 + rendement) × (1 − frais), les frais portent sur toute l'épargne (frais composés) ;</li>
 * <li>à chaque fin d'année du contrat, les prélèvements sociaux sont retirés des intérêts de l'année du fonds en
 * euros (ceux des unités de compte sont dus à la sortie).</li>
 * </ul>
 * Taux exprimés en fraction (0,04 pour 4 %). Montants en euros non arrondis : l'arrondi est fait à l'affichage.
 */
public final class CalculAssuranceVie {

	private static final int MOIS = 12;

	/** Fréquence des versements programmés : un versement tous les {@code pasMois} mois ; 0 : aucun. */
	public enum Frequence {
		MENSUELLE(1), TRIMESTRIELLE(3), AUCUNE(0);

		private final int pasMois;

		Frequence(int pasMois) {
			this.pasMois = pasMois;
		}
	}

	public record Entree(double versementInitial, double versementProgramme, Frequence frequence, int dureeAns,
			double partFondsEuros, double rendementFondsEuros, double rendementUc, double fraisFondsEuros,
			double fraisUc, double fraisVersement, double tauxPrelevementsSociaux) {

		/** Même projection sans frais de gestion ni frais sur versement (frais estimés = capital sans frais − capital avec frais). */
		Entree sansFrais() {
			return new Entree(versementInitial, versementProgramme, frequence, dureeAns, partFondsEuros,
					rendementFondsEuros, rendementUc, 0, 0, 0, tauxPrelevementsSociaux);
		}

	}

	/** Situation à la fin d'une année du contrat : versements cumulés et capital. */
	public record Annee(int annee, double verse, double capital) {
	}

	/** verse : versements, frais compris ; investi : versements moins les frais sur versement (CU-708). */
	public record Projection(double verse, double investiFondsEuros, double investiUc, double capitalFondsEuros,
			double capitalUc, List<Annee> annees) {

		public double investi() {
			return investiFondsEuros + investiUc;
		}

		public double capital() {
			return capitalFondsEuros + capitalUc;
		}

		/** Gains du montant investi en fonds en euros, nets des prélèvements sociaux déjà retirés chaque année. */
		public double gainsFondsEuros() {
			return capitalFondsEuros - investiFondsEuros;
		}

		public double gainsUc() {
			return capitalUc - investiUc;
		}

	}

	private CalculAssuranceVie() {
	}

	public static Projection projeter(Entree e) {
		double croissanceEuros = mensuel(e.rendementFondsEuros(), e.fraisFondsEuros());
		double croissanceUc = mensuel(e.rendementUc(), e.fraisUc());
		double euros = 0;
		double uc = 0;
		double verse = 0;
		double investiEuros = 0;
		double investiUc = 0;
		List<Annee> annees = new ArrayList<>();
		for (int annee = 1; annee <= e.dureeAns(); annee++) {
			double eurosDebut = euros;
			double investiEurosAnnee = 0;
			for (int mois = 0; mois < MOIS; mois++) {
				double versement = versement(e, annee, mois);
				double investi = versement * (1 - e.fraisVersement());
				double investiMoisEuros = investi * e.partFondsEuros();
				euros = (euros + investiMoisEuros) * croissanceEuros;
				uc = (uc + investi - investiMoisEuros) * croissanceUc;
				verse += versement;
				investiEurosAnnee += investiMoisEuros;
				investiUc += investi - investiMoisEuros;
			}
			// Intérêts du montant investi : les frais sur versement ne sont pas une perte du fonds en euros.
			double interets = euros - eurosDebut - investiEurosAnnee;
			if (interets > 0) {
				euros -= interets * e.tauxPrelevementsSociaux();
			}
			investiEuros += investiEurosAnnee;
			annees.add(new Annee(annee, verse, euros + uc));
		}
		return new Projection(verse, investiEuros, investiUc, euros, uc, annees);
	}

	private static double versement(Entree e, int annee, int mois) {
		double initial = annee == 1 && mois == 0 ? e.versementInitial() : 0;
		int pas = e.frequence().pasMois;
		return initial + (pas > 0 && mois % pas == 0 ? e.versementProgramme() : 0);
	}

	/** Croissance mensuelle avec frais composés, partagée avec le simulateur PER (CU-555). */
	public static double mensuel(double rendement, double frais) {
		return Math.pow(1 + rendement, 1.0 / MOIS) * Math.pow(1 - frais, 1.0 / MOIS);
	}

}
