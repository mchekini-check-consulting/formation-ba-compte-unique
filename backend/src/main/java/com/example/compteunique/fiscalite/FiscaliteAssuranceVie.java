package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-549 (AV-19) : fiscalité d'un rachat total d'assurance vie (versements depuis le 27/09/2017), fonction publique du
 * module Fiscalité (ADR-001), lue par le simulateur (AV-18) et plus tard par AV-11. Paramètre daté : la version en
 * vigueur est la plus récente dont la date de début est passée (date métier) ; on ajoute une version, on n'en modifie
 * jamais (BA, 17/12/2026). Ancienneté comptée depuis l'ouverture du contrat.
 */
@Service
@Loggable
public class FiscaliteAssuranceVie {

	static final String PAGE = "/test/parametres";

	private static final double CENT = 100;

	/**
	 * AV-11 (CU-340) : un virement de rachat partiel, tous supports confondus. Valeur et primes nettes du contrat sont
	 * celles d'avant le rachat ; primesTousContrats : cumul de la cliente (seuil du taux réduit) ; bareme : sans effet à
	 * partir de l'ancienneté de référence.
	 */
	public record RachatPartiel(BigDecimal montant, BigDecimal valeurAvant, BigDecimal primesAvant,
			BigDecimal primesTousContrats, int anciennete, boolean couple, BigDecimal abattementDejaUtilise,
			boolean bareme) {
	}

	/** Résultat au centime. impot vide : option barème, ni calculé ni prélevé. */
	public record PrelevementsRachat(BigDecimal gains, BigDecimal abattementUtilise, BigDecimal abattementRestant,
			BigDecimal impot, BigDecimal prelevementsSociaux, BigDecimal net) {
	}

	/** Une version : taux en %, montants en euros. */
	public record Valeurs(LocalDate debutValidite, BigDecimal tauxForfaitairePct, BigDecimal tauxReduitPct,
			BigDecimal abattementSeul, BigDecimal abattementCouple, BigDecimal seuilVersements,
			BigDecimal tauxPrelevementsSociauxPct, int ancienneteAns) {

		/**
		 * Impôt sur le revenu des gains d'un rachat total ; aucun impôt sans gain. Avant l'ancienneté : taux forfaitaire
		 * sur tous les gains. Après : abattement (personne seule ou couple), puis taux réduit sur la part des gains liée
		 * aux versements jusqu'au seuil (seuil / versements) et taux forfaitaire au-delà. L'abattement s'impute d'abord
		 * sur la part au taux réduit (règle fiscale, BA 17/12/2026).
		 */
		public double impot(double gains, double versements, int anciennete, boolean couple) {
			if (gains <= 0) {
				return 0;
			}
			double forfaitaire = tauxForfaitairePct.doubleValue() / CENT;
			if (anciennete < ancienneteAns) {
				return gains * forfaitaire;
			}
			double partReduite = versements <= 0 ? gains
					: gains * Math.min(1, seuilVersements.doubleValue() / versements);
			double abattement = abattement(couple).doubleValue();
			double reduiteImposable = Math.max(0, partReduite - abattement);
			double pleineImposable = Math.max(0, gains - partReduite - Math.max(0, abattement - partReduite));
			return reduiteImposable * tauxReduitPct.doubleValue() / CENT + pleineImposable * forfaitaire;
		}

		/** Prélèvements sociaux sur des gains ; aucun sans gain. L'abattement ne s'y applique jamais. */
		public double prelevementsSociaux(double gains) {
			return Math.max(0, gains) * tauxPrelevementsSociauxPct.doubleValue() / CENT;
		}

		/**
		 * AV-11 (CU-340) : seul calcul de la fiscalité d'un rachat partiel, en décimal exact. La conformité doit encore
		 * confirmer que l'abattement s'applique au moment du rachat : la règle ne se change qu'ici.
		 */
		public PrelevementsRachat rachatPartiel(RachatPartiel r) {
			BigDecimal gains = gains(r);
			BigDecimal disponible = abattement(r.couple()).subtract(r.abattementDejaUtilise()).max(BigDecimal.ZERO);
			BigDecimal utilise = BigDecimal.ZERO;
			BigDecimal impot;
			if (r.anciennete() >= ancienneteAns) {
				utilise = gains.min(disponible);
				BigDecimal partReduite = r.primesTousContrats().compareTo(seuilVersements) <= 0 ? gains
						: gains.multiply(seuilVersements).divide(r.primesTousContrats(), MathContext.DECIMAL128);
				// L'abattement s'impute d'abord sur la part au taux réduit, comme dans impot() (BA, 17/12/2026).
				BigDecimal surPartReduite = utilise.min(partReduite);
				BigDecimal auTauxReduit = partReduite.subtract(surPartReduite);
				BigDecimal auTauxForfaitaire = gains.subtract(partReduite).subtract(utilise.subtract(surPartReduite));
				impot = Arrondi.euros(pourcent(auTauxReduit, tauxReduitPct)
						.add(pourcent(auTauxForfaitaire, tauxForfaitairePct)));
			} else {
				impot = r.bareme() ? null : Arrondi.euros(pourcent(gains, tauxForfaitairePct));
			}
			BigDecimal sociaux = Arrondi.euros(pourcent(gains, tauxPrelevementsSociauxPct));
			BigDecimal net = r.montant().subtract(sociaux).subtract(impot == null ? BigDecimal.ZERO : impot);
			return new PrelevementsRachat(gains, Arrondi.euros(utilise), Arrondi.euros(disponible.subtract(utilise)),
					impot, sociaux, Arrondi.euros(net));
		}

		/** Montant × (valeur − primes) ÷ valeur, sur tout le contrat ; jamais négatif. */
		private static BigDecimal gains(RachatPartiel r) {
			BigDecimal plusValue = r.valeurAvant().subtract(r.primesAvant());
			return plusValue.signum() <= 0 ? Arrondi.euros(BigDecimal.ZERO)
					: Arrondi.euros(r.montant().multiply(plusValue), r.valeurAvant());
		}

		private static BigDecimal pourcent(BigDecimal base, BigDecimal tauxPct) {
			return base.multiply(tauxPct).movePointLeft(2);
		}

		public BigDecimal abattement(boolean couple) {
			return couple ? abattementCouple : abattementSeul;
		}

	}

	private final ParametreFiscalAvRepository versions;
	private final DateMetier dateMetier;
	private final JournalRecette journal;

	public FiscaliteAssuranceVie(ParametreFiscalAvRepository versions, DateMetier dateMetier, JournalRecette journal) {
		this.versions = versions;
		this.dateMetier = dateMetier;
		this.journal = journal;
	}

	/** Version en vigueur à la date métier ; avant la première version : la première. */
	@Transactional(readOnly = true)
	public Valeurs enVigueur() {
		return enVigueurLe(dateMetier.aujourdhui());
	}

	/** AV-11 : version en vigueur à une date (exécution d'un rachat) ; avant la première version : la première. */
	@Transactional(readOnly = true)
	public Valeurs enVigueurLe(LocalDate date) {
		List<ParametreFiscalAv> toutes = versions.findAllByOrderByDebutValiditeDesc();
		if (toutes.isEmpty()) {
			throw new IllegalStateException("Aucun paramètre fiscal de l'assurance vie");
		}
		return toutes.stream().filter(v -> !v.getDebutValidite().isAfter(date)).findFirst()
				.orElseGet(toutes::getLast).valeurs();
	}

	/** Années entières depuis l'ouverture du contrat : 8 ans atteints le jour anniversaire. */
	public static int anciennete(LocalDate ouverture, LocalDate le) {
		return Period.between(ouverture, le).getYears();
	}

	/** Toutes les versions, de la plus récente à la plus ancienne (/test/parametres). */
	@Transactional(readOnly = true)
	public List<Valeurs> versions() {
		return versions.findAllByOrderByDebutValiditeDesc().stream().map(ParametreFiscalAv::valeurs).toList();
	}

	/** Outil de recette : nouvelle version datée ; refus 400 si une valeur manque ou sort des limites, 409 si la date existe. */
	@Transactional
	public Valeurs ajouter(Valeurs v) {
		if (v == null || v.debutValidite() == null || !pourcentage(v.tauxForfaitairePct())
				|| !pourcentage(v.tauxReduitPct()) || !pourcentage(v.tauxPrelevementsSociauxPct())
				|| !positif(v.abattementSeul()) || !positif(v.abattementCouple()) || !positif(v.seuilVersements())
				|| v.seuilVersements().signum() == 0 || v.ancienneteAns() < 1 || v.ancienneteAns() > 50) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, "Renseignez la date de début, des taux entre 0 et 100 %, "
					+ "des montants positifs (seuil supérieur à 0) et une ancienneté de 1 à 50 ans.");
		}
		if (versions.existsByDebutValidite(v.debutValidite())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, "Une version commence déjà le " + v.debutValidite()
					+ " : choisissez une autre date (une version n'est jamais modifiée).");
		}
		Valeurs ajoutee = versions.saveAndFlush(new ParametreFiscalAv(v, dateMetier.maintenant().toOffsetDateTime()))
				.valeurs();
		journal.enregistrer(PAGE, "Fiscalité de l'assurance vie", "—", "version du " + v.debutValidite());
		return ajoutee;
	}

	static boolean pourcentage(BigDecimal valeur) {
		return positif(valeur) && valeur.compareTo(BigDecimal.valueOf(CENT)) <= 0 && valeur.scale() <= 2;
	}

	static boolean positif(BigDecimal valeur) {
		return valeur != null && valeur.signum() >= 0;
	}

}
