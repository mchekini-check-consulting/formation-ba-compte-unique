package com.example.compteunique.simulateurper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleUnaryOperator;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntUnaryOperator;

import com.example.compteunique.simulateurav.CalculAssuranceVie;

/**
 * CU-555 (PER-27) et CU-556 (PER-28) : moteur de projection d'un PER, pur et sans état (BA, 17/12/2026).
 * <ul>
 * <li>Années civiles : la première va du mois de la date métier au 31/12, puis des années pleines jusqu'à l'âge de
 * départ. L'âge augmente d'un an au 1er janvier de chaque année simulée.</li>
 * <li>Versements en début de mois ; rendement et frais composés comme l'assurance vie (même taux mensuel). Pas de
 * prélèvements sociaux annuels : ils sont pris à la sortie.</li>
 * <li>CU-708 : les frais sur versement sont retirés de chaque versement avant son investissement ; la déduction porte sur
 * le versement, frais compris (BOI-IR-BASE-20-50-10, remarque 3).</li>
 * <li>Chaque versement est déduit dans la limite du plafond disponible (plafond de l'année, puis plafonds reportés du
 * plus ancien au plus récent, puis plafond du conjoint), non déduit au-delà, toujours non déduit à partir de l'âge
 * limite. Deux compteurs suivis jusqu'au bout : capital issu des versements déduits et non déduits.</li>
 * <li>Gestion pilotée : au 1er janvier, chaque compteur est replacé à la part sécurisée de l'année (sécurisation
 * progressive). Gestion libre : la part en fonds en euros ne change pas.</li>
 * <li>Plafond de l'année en cours non détaillé (un seul montant, qui contient des reports) : il ne vaut que pour l'année
 * en cours. Plafonds suivants : plafondFutur(année) ; leur reliquat est reporté selon dureeReport(année du plafond).</li>
 * </ul>
 * Taux en fraction (0,04 pour 4 %), montants en euros non arrondis.
 */
public final class CalculPer {

	private static final int MOIS = 12;

	/** Plafond non utilisé d'une année passée, utilisable jusqu'au 31/12 de jusquEn. */
	public record Report(int annee, double montant, int jusquEn) {
	}

	public record Entree(int anneeDebut, int moisDebut, int ageActuel, int ageDepart, int ageLimiteDeduction,
			double versementInitial, double versementMensuel, double versementAnnuel, double plafondAnnee,
			boolean plafondsDetailles, List<Report> reports, double plafondConjoint, IntToDoubleFunction plafondFutur,
			IntUnaryOperator dureeReport, DoubleUnaryOperator economie, IntToDoubleFunction partFondsEuros,
			boolean pilotee, double rendementFondsEuros, double rendementUc, double fraisFondsEuros, double fraisUc,
			double fraisVersement) {

		Entree sansFrais() {
			return new Entree(anneeDebut, moisDebut, ageActuel, ageDepart, ageLimiteDeduction, versementInitial,
					versementMensuel, versementAnnuel, plafondAnnee, plafondsDetailles, reports, plafondConjoint,
					plafondFutur, dureeReport, economie, partFondsEuros, pilotee, rendementFondsEuros, rendementUc, 0, 0,
					0);
		}

	}

	/** Une année civile : versements de l'année (déduits / non déduits), économie d'impôt, part sécurisée, capital. */
	public record Annee(int annee, int age, double verse, double deduit, double nonDeduit, double economie,
			double partFondsEuros, double capital) {
	}

	/**
	 * Résultat. plafondsRestants : plafonds encore utilisables après l'année en cours ; plafondsPerdus : plafonds
	 * reportés qui expirent au 31/12 de l'année en cours sans être utilisés ; resteAnneeEnCours : plafond de l'année
	 * en cours (et du conjoint) non utilisé.
	 */
	public record Projection(double verseDeduit, double verseNonDeduit, double capitalDeduit, double capitalNonDeduit,
			double economies, List<Annee> annees, List<Report> plafondsRestants, List<Report> plafondsPerdus,
			double resteAnneeEnCours, List<double[]> flux) {

		public double verse() {
			return verseDeduit + verseNonDeduit;
		}

		public double capital() {
			return capitalDeduit + capitalNonDeduit;
		}

	}

	/** Un compteur : capital placé en fonds en euros et en unités de compte. */
	private static final class Compteur {
		private double euros;
		private double uc;
		private double verse;

		void verser(double montant, double part, double fraisVersement) {
			double investi = montant * (1 - fraisVersement);
			euros += investi * part;
			uc += investi * (1 - part);
			verse += montant;
		}

		void replacer(double part) {
			double total = euros + uc;
			euros = total * part;
			uc = total - euros;
		}

		void croitre(double croissanceEuros, double croissanceUc) {
			euros *= croissanceEuros;
			uc *= croissanceUc;
		}

		double capital() {
			return euros + uc;
		}
	}

	/** Plafond en cours d'utilisation ; reporte : son reliquat est reporté en fin d'année. */
	private static final class Plafond {
		private final int annee;
		private final int jusquEn;
		private double reste;

		Plafond(int annee, double montant, int jusquEn) {
			this.annee = annee;
			this.reste = montant;
			this.jusquEn = jusquEn;
		}

		double imputer(double montant) {
			double impute = Math.min(reste, montant);
			reste -= impute;
			return impute;
		}
	}

	private CalculPer() {
	}

	public static Projection projeter(Entree e) {
		Simulation s = new Simulation(e);
		for (int k = 0; k < e.ageDepart() - e.ageActuel(); k++) {
			s.annee(k);
		}
		return new Projection(s.deduit.verse, s.nonDeduit.verse, s.deduit.capital(), s.nonDeduit.capital(), s.economies,
				s.annees, s.restants, s.perdus, s.resteAnneeEnCours, s.flux);
	}

	/** Versement du mois : mensuel, plus l'annuel au premier mois simulé de l'année, plus l'initial au tout premier mois. */
	private static double versementDuMois(Entree e, boolean premiere, int mois) {
		int premierMois = premiere ? e.moisDebut() : 0;
		double versement = e.versementMensuel();
		if (mois == premierMois) {
			versement += e.versementAnnuel() + (premiere ? e.versementInitial() : 0);
		}
		return versement;
	}

	/** Imputation (PER-28) : plafond de l'année, puis reports du plus ancien au plus récent, puis plafond du conjoint. */
	private static double imputer(double versement, Plafond plafondAnnee, List<Plafond> reports, Plafond conjoint) {
		double partDeduite = plafondAnnee.imputer(versement);
		for (Plafond r : reports) {
			partDeduite += r.imputer(versement - partDeduite);
		}
		return partDeduite + conjoint.imputer(versement - partDeduite);
	}

	/** État de la projection, année civile par année civile (mêmes règles que décrites sur {@link #projeter}). */
	private static final class Simulation {
		private final Entree e;
		private final double croissanceEuros;
		private final double croissanceUc;
		private final Compteur deduit = new Compteur();
		private final Compteur nonDeduit = new Compteur();
		private final List<Plafond> reports;
		private final List<Annee> annees = new ArrayList<>();
		private final List<double[]> flux = new ArrayList<>();
		private List<Report> restants = List.of();
		private List<Report> perdus = List.of();
		private double resteAnneeEnCours;
		private double economies;
		private int moisEcoule;

		Simulation(Entree e) {
			this.e = e;
			croissanceEuros = CalculAssuranceVie.mensuel(e.rendementFondsEuros(), e.fraisFondsEuros());
			croissanceUc = CalculAssuranceVie.mensuel(e.rendementUc(), e.fraisUc());
			reports = new ArrayList<>(e.reports().stream()
					.filter(r -> r.jusquEn() >= e.anneeDebut() && r.montant() > 0)
					.sorted(Comparator.comparingInt(Report::annee)).map(r -> new Plafond(r.annee(), r.montant(), r.jusquEn()))
					.toList());
		}

		void annee(int k) {
			int annee = e.anneeDebut() + k;
			int age = e.ageActuel() + k;
			double part = e.partFondsEuros().applyAsDouble(e.ageDepart() - age);
			if (e.pilotee()) {
				deduit.replacer(part);
				nonDeduit.replacer(part);
			}
			boolean premiere = k == 0;
			double montantPlafond = premiere ? e.plafondAnnee() : e.plafondFutur().applyAsDouble(annee);
			Plafond plafondAnnee = new Plafond(annee, montantPlafond, annee + e.dureeReport().applyAsInt(annee));
			Plafond conjoint = new Plafond(annee, premiere ? e.plafondConjoint() : 0, annee);
			boolean deductible = age < e.ageLimiteDeduction();
			double verseAnnee = 0;
			double deduitAnnee = 0;
			for (int mois = premiere ? e.moisDebut() : 0; mois < MOIS; mois++) {
				double versement = versementDuMois(e, premiere, mois);
				double partDeduite = deductible && versement > 0 ? imputer(versement, plafondAnnee, reports, conjoint) : 0;
				mois(versement, partDeduite, part);
				verseAnnee += versement;
				deduitAnnee += partDeduite;
			}
			double economie = deduitAnnee > 0 ? e.economie().applyAsDouble(deduitAnnee) : 0;
			economies += economie;
			if (economie > 0) {
				flux.add(new double[] { moisEcoule, economie });
			}
			cloturer(annee, premiere, plafondAnnee, conjoint);
			annees.add(new Annee(annee, age, verseAnnee, deduitAnnee, verseAnnee - deduitAnnee, economie, part,
					deduit.capital() + nonDeduit.capital()));
		}

		private void mois(double versement, double partDeduite, double part) {
			deduit.verser(partDeduite, part, e.fraisVersement());
			nonDeduit.verser(versement - partDeduite, part, e.fraisVersement());
			deduit.croitre(croissanceEuros, croissanceUc);
			nonDeduit.croitre(croissanceEuros, croissanceUc);
			if (versement > 0) {
				flux.add(new double[] { moisEcoule, -versement });
			}
			moisEcoule++;
		}

		/** Fin d'année : reliquat du plafond reporté (sauf plafond de l'année en cours saisi en un seul montant). */
		private void cloturer(int annee, boolean premiere, Plafond plafondAnnee, Plafond conjoint) {
			if (!premiere || e.plafondsDetailles()) {
				reports.add(plafondAnnee);
			}
			if (premiere) {
				resteAnneeEnCours = plafondAnnee.reste + conjoint.reste;
				perdus = reports.stream().filter(r -> r.jusquEn == annee && r.reste > 0 && r != plafondAnnee)
						.map(r -> new Report(r.annee, r.reste, r.jusquEn)).toList();
			}
			reports.removeIf(r -> r.jusquEn <= annee || r.reste <= 0);
			if (premiere) {
				restants = reports.stream().map(r -> new Report(r.annee, r.reste, r.jusquEn)).toList();
			}
		}
	}

	/** Capital sans frais de gestion ni frais sur versement (frais estimés = capital sans frais − capital avec frais). */
	public static double capitalSansFrais(Entree e) {
		return projeter(e.sansFrais()).capital();
	}

	/**
	 * Taux annuel qui annule les flux (mois écoulés depuis le début, montant) et le montant final reçu au mois
	 * moisFin ; vide si aucun taux entre −99 % et +100 % ne convient.
	 */
	public static Double rendementAnnuel(List<double[]> flux, double montantFinal, int moisFin) {
		double bas = -0.99;
		double haut = 1;
		if (valeur(flux, montantFinal, moisFin, bas) * valeur(flux, montantFinal, moisFin, haut) > 0) {
			return null;
		}
		for (int i = 0; i < 200; i++) {
			double milieu = (bas + haut) / 2;
			if (valeur(flux, montantFinal, moisFin, bas) * valeur(flux, montantFinal, moisFin, milieu) <= 0) {
				haut = milieu;
			} else {
				bas = milieu;
			}
		}
		return (bas + haut) / 2;
	}

	private static double valeur(List<double[]> flux, double montantFinal, int moisFin, double taux) {
		double total = montantFinal / Math.pow(1 + taux, moisFin / (double) MOIS);
		for (double[] f : flux) {
			total += f[1] / Math.pow(1 + taux, f[0] / MOIS);
		}
		return total;
	}

}
