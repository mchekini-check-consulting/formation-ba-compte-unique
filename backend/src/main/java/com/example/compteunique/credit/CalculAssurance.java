package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.fasterxml.jackson.annotation.JsonFormat;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** CU-606 : coûts, garanties exigées et conditions d'un accord sans question de santé, sans état. */
final class CalculAssurance {

	/** Au-delà, l'assureur pose ses questions ; 200 000 € exactement restent sans question. */
	static final BigDecimal MONTANT_SANS_QUESTION = new BigDecimal("200000");
	static final int AGE_SANS_QUESTION = 60;
	/** Date de départ du prêt sans date limite. */
	static final int DEPART_MOIS = 3;

	private static final int HUIT_ANS = 96;
	private static final BigDecimal CENT = new BigDecimal("100");

	private CalculAssurance() {
	}

	/** Garanties qu'un contrat peut devoir comporter, avec leur explication. */
	@JsonFormat(shape = JsonFormat.Shape.OBJECT)
	public enum GarantieAssurance {
		DECES("Décès", "l'assurance rembourse le prêt en cas de décès."),
		PERTE_AUTONOMIE("Perte totale d'autonomie",
				"vous ne pouvez plus travailler et vous avez besoin d'une aide pour les gestes de tous les jours."),
		INVALIDITE("Invalidité", "votre capacité à travailler est réduite durablement."),
		ARRET_TRAVAIL("Arrêt de travail", "vous ne pouvez pas travailler pendant un temps.");

		private final String libelle;
		private final String explication;

		GarantieAssurance(String libelle, String explication) {
			this.libelle = libelle;
			this.explication = explication;
		}

		public String getCode() {
			return name();
		}

		public String getLibelle() {
			return libelle;
		}

		public String getExplication() {
			return explication;
		}
	}

	/** Coûts en euros ; total : décalage compris. */
	@Embeddable
	public record Cout(@Column(name = "cout_mensuel", nullable = false, precision = 12, scale = 2) BigDecimal mensuel,
			@Column(name = "cout_huit_ans", nullable = false, precision = 12, scale = 2) BigDecimal huitAns,
			@Column(name = "cout_total", nullable = false, precision = 12, scale = 2) BigDecimal total) {
	}

	/** La perte d'emploi n'est jamais exigée. */
	static List<GarantieAssurance> exigees(UsageBien usage) {
		return usage == UsageBien.LOCATION ? List.of(GarantieAssurance.DECES, GarantieAssurance.PERTE_AUTONOMIE)
				: List.of(GarantieAssurance.values());
	}

	/** tarifPct : par an, sur le montant emprunté ; payé aussi pendant le décalage. */
	static Cout banque(BigDecimal montant, int mois, BigDecimal tarifPct) {
		BigDecimal mensuel = CalculCredit.assuranceMensuelle(montant, tarifPct);
		return new Cout(mensuel, mensuel.multiply(BigDecimal.valueOf(Math.min(HUIT_ANS, mois))),
				mensuel.multiply(BigDecimal.valueOf(mois)));
	}

	/** Coûts écrits dans le contrat ; seul le coût par mois est calculé. */
	static Cout autre(BigDecimal total, BigDecimal huitAns, int mois) {
		return new Cout(Arrondi.euros(total, BigDecimal.valueOf(mois)), Arrondi.euros(huitAns), Arrondi.euros(total));
	}

	/** Les mois sont ajoutés en une fois : passer par un mois court ne change pas le jour. */
	static LocalDate finDuPret(LocalDate dateLimite, LocalDate aujourdhui, int mois) {
		return (dateLimite == null ? aujourdhui.plusMonths(DEPART_MOIS) : dateLimite).plusMonths(mois);
	}

	/** Né un 29 février : l'anniversaire d'une année sans 29 février est compté le 28. Naissance inconnue : non. */
	static boolean avantSoixanteAns(LocalDate finDuPret, LocalDate naissance) {
		return naissance != null && finDuPret.isBefore(naissance.plusYears(AGE_SANS_QUESTION));
	}

	/** Part assurée, en euros, d'un prêt immobilier en cours. */
	static BigDecimal assure(BigDecimal capitalRestant, int partPct) {
		return capitalRestant.multiply(BigDecimal.valueOf(partPct)).divide(CENT);
	}

	static boolean montantSansQuestion(BigDecimal montant, Collection<BigDecimal> autresParts) {
		return autresParts.stream().reduce(montant, BigDecimal::add).compareTo(MONTANT_SANS_QUESTION) <= 0;
	}

}
