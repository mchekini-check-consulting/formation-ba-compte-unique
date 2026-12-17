package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
		LocalDate aujourdhui = dateMetier.aujourdhui();
		List<ParametreFiscalAv> toutes = versions.findAllByOrderByDebutValiditeDesc();
		if (toutes.isEmpty()) {
			throw new IllegalStateException("Aucun paramètre fiscal de l'assurance vie");
		}
		return toutes.stream().filter(v -> !v.getDebutValidite().isAfter(aujourdhui)).findFirst()
				.orElseGet(toutes::getLast).valeurs();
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
