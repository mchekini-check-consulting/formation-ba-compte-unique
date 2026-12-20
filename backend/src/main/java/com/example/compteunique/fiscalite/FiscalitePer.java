package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-555 à CU-557 : fiscalité du PER d'un salarié, fonction publique du module Fiscalité (ADR-001), lue par le
 * simulateur PER (et plus tard par PER-30 à PER-32). Paramètre daté, comme la fiscalité de l'assurance vie : la version
 * en vigueur est la plus récente dont la date de début est passée (date métier) ; on ajoute une version, on n'en
 * modifie jamais (BA, 17/12/2026).
 */
@Service
@Loggable
public class FiscalitePer {

	static final String PAGE = "/test/parametres";

	private static final double CENT = 100;

	/**
	 * Une version : taux en %, PASS en euros. passParAnnee, reportParAnneePlafond et fractionRenteParAge : listes
	 * « clé=valeur;… » (voir {@link Paliers}).
	 */
	public record Valeurs(LocalDate debutValidite, String passParAnnee, String reportParAnneePlafond,
			BigDecimal tauxPlafondPct, BigDecimal passMax, int ageLimiteDeduction, BigDecimal tauxForfaitairePct,
			BigDecimal tauxPrelevementsSociauxPct, BigDecimal abattementRentePct, String fractionRenteParAge) {

		/** PASS d'une année ; après la dernière année connue, le dernier PASS de la table. */
		public double pass(int annee) {
			return Paliers.lire(passParAnnee).valeur(annee).doubleValue();
		}

		/**
		 * Plafond de déduction des versements d'une année : le plus élevé entre taux × revenus professionnels (limités
		 * à passMax PASS) et taux × PASS, avec le PASS de l'année précédente. Sans revenu : taux × PASS (minimum).
		 */
		public double plafond(int anneeVersements, Double revenusProfessionnels) {
			double pass = pass(anneeVersements - 1);
			double taux = tauxPlafondPct.doubleValue() / CENT;
			double revenus = revenusProfessionnels == null ? 0
					: Math.min(revenusProfessionnels, passMax.doubleValue() * pass);
			return Math.max(taux * revenus, taux * pass);
		}

		/** Années de report d'un plafond non utilisé : il reste utilisable jusqu'au 31/12 de anneePlafond + durée. */
		public int dureeReport(int anneePlafond) {
			return Paliers.lire(reportParAnneePlafond).valeur(anneePlafond).intValue();
		}

		/** Rente à titre onéreux : fraction imposable (fraction de 1) selon l'âge au premier versement de la rente. */
		public double fractionRente(int age) {
			return Paliers.lire(fractionRenteParAge).valeur(age).doubleValue() / CENT;
		}

		public double tauxForfaitaire() {
			return tauxForfaitairePct.doubleValue() / CENT;
		}

		public double tauxPrelevementsSociaux() {
			return tauxPrelevementsSociauxPct.doubleValue() / CENT;
		}

		public double abattementRente() {
			return abattementRentePct.doubleValue() / CENT;
		}

	}

	/**
	 * Impôt au barème d'un revenu net imposable, par le quotient familial (revenu / parts), hors décote et plafonnement
	 * du quotient familial (CU-556). Tranches triées par début croissant.
	 */
	public static double impotBareme(double revenu, double parts, List<BaremesImpot.Tranche> tranches) {
		double quotient = Math.max(0, revenu) / parts;
		double impot = 0;
		for (int i = 0; i < tranches.size(); i++) {
			double debut = tranches.get(i).debutEuros();
			double fin = i + 1 < tranches.size() ? tranches.get(i + 1).debutEuros() : Double.MAX_VALUE;
			if (quotient > debut) {
				impot += (Math.min(quotient, fin) - debut) * tranches.get(i).taux() / CENT;
			}
		}
		return impot * parts;
	}

	private final ParametreFiscalPerRepository versions;
	private final DateMetier dateMetier;
	private final JournalRecette journal;

	public FiscalitePer(ParametreFiscalPerRepository versions, DateMetier dateMetier, JournalRecette journal) {
		this.versions = versions;
		this.dateMetier = dateMetier;
		this.journal = journal;
	}

	/** Version en vigueur à la date métier ; avant la première version : la première. */
	@Transactional(readOnly = true)
	public Valeurs enVigueur() {
		LocalDate aujourdhui = dateMetier.aujourdhui();
		List<ParametreFiscalPer> toutes = versions.findAllByOrderByDebutValiditeDesc();
		if (toutes.isEmpty()) {
			throw new IllegalStateException("Aucun paramètre fiscal du PER");
		}
		return toutes.stream().filter(v -> !v.getDebutValidite().isAfter(aujourdhui)).findFirst()
				.orElseGet(toutes::getLast).valeurs();
	}

	/** Toutes les versions, de la plus récente à la plus ancienne (/test/parametres). */
	@Transactional(readOnly = true)
	public List<Valeurs> versions() {
		return versions.findAllByOrderByDebutValiditeDesc().stream().map(ParametreFiscalPer::valeurs).toList();
	}

	/** Outil de recette : nouvelle version datée ; refus 400 si une valeur manque ou est mal écrite, 409 si la date existe. */
	@Transactional
	public Valeurs ajouter(Valeurs v) {
		if (v == null || v.debutValidite() == null
				|| !Stream.of(v.tauxPlafondPct(), v.tauxForfaitairePct(), v.tauxPrelevementsSociauxPct(),
						v.abattementRentePct()).allMatch(FiscaliteAssuranceVie::pourcentage)
				|| v.passMax() == null || v.passMax().signum() <= 0 || v.ageLimiteDeduction() < 18
				|| v.ageLimiteDeduction() > 120 || Stream.of(v.passParAnnee(), v.reportParAnneePlafond(),
						v.fractionRenteParAge()).anyMatch(t -> Paliers.lire(t) == null)) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, "Renseignez la date de début, des taux entre 0 et 100 %, "
					+ "un nombre de PASS supérieur à 0, un âge limite de 18 à 120 ans et des listes écrites "
					+ "« clé=valeur;clé=valeur » (exemple : 2025=47100;2026=48060).");
		}
		if (versions.existsByDebutValidite(v.debutValidite())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, "Une version commence déjà le " + v.debutValidite()
					+ " : choisissez une autre date (une version n'est jamais modifiée).");
		}
		Valeurs ajoutee = versions.saveAndFlush(new ParametreFiscalPer(v, dateMetier.maintenant().toOffsetDateTime()))
				.valeurs();
		journal.enregistrer(PAGE, "Fiscalité du PER", "—", "version du " + v.debutValidite());
		return ajoutee;
	}

}
