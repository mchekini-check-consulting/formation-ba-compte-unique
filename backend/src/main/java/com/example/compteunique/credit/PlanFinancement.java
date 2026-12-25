package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-605 : dernier plan de financement validé d'un dossier (V81), remplacé à la validation suivante. */
@Entity
@Table(schema = "credit", name = "plan_financement")
public class PlanFinancement {

	/**
	 * Un plan complet, du jour ou validé : projet, choix, montants, taux et frais utilisés. mensualitePendant : vide sans
	 * décalage. jourPrelevement : vide tant qu'il n'est pas choisi, jamais dans un plan validé. tauxAssurancePct : tarif normal
	 * de la banque ; vide pour un autre assureur ou un prix particulier (CU-606).
	 */
	@Embeddable
	public record Contenu(@Enumerated(EnumType.STRING) @Column(name = "nature_bien", length = 20) NatureBien natureBien,
			@Enumerated(EnumType.STRING) @Column(name = "usage_bien", length = 30) UsageBien usage,
			@Column(precision = 12, scale = 2) BigDecimal prix, @Column(precision = 12, scale = 2) BigDecimal travaux,
			@Column(name = "frais_agence", precision = 12, scale = 2) BigDecimal fraisAgence,
			@Column(name = "frais_notaire", precision = 12, scale = 2) BigDecimal fraisNotaire,
			@Column(precision = 12, scale = 2) BigDecimal apport, @Column(precision = 12, scale = 2) BigDecimal montant,
			@Column(name = "duree_ans") int dureeAns, @Column(name = "decalage_mois") int decalageMois,
			@Column(name = "jour_prelevement") Integer jourPrelevement,
			@Column(name = "mensualite_pendant", precision = 12, scale = 2) BigDecimal mensualitePendant,
			@Column(precision = 12, scale = 2) BigDecimal mensualite,
			@Column(name = "cout_total", precision = 12, scale = 2) BigDecimal coutTotal,
			@Column(name = "taeg_pct", precision = 5, scale = 2) BigDecimal taegPct,
			@Column(name = "taux_nominal_pct", precision = 5, scale = 2) BigDecimal tauxNominalPct,
			@Column(name = "taux_assurance_pct", precision = 5, scale = 2) BigDecimal tauxAssurancePct,
			@Column(name = "assurance_mensuelle", precision = 12, scale = 2) BigDecimal assuranceMensuelle,
			@Column(name = "garantie_pct", precision = 5, scale = 2) BigDecimal garantiePct,
			@Column(name = "frais_dossier", precision = 12, scale = 2) BigDecimal fraisDossier,
			@Column(name = "frais_garantie", precision = 12, scale = 2) BigDecimal fraisGarantie,
			@Column(name = "taux_usure_pct", precision = 5, scale = 2) BigDecimal tauxUsurePct) {

		/** Ce que le projet coûte, toujours égal à l'apport plus le prêt. */
		@JsonProperty
		public BigDecimal coutProjet() {
			return prix.add(travaux).add(fraisAgence).add(fraisNotaire);
		}

		/** Argent de la cliente : apport, frais de dossier et garantie. */
		@JsonProperty
		public BigDecimal aPrevoir() {
			return apport.add(fraisDossier).add(fraisGarantie);
		}

		/** CU-606 : ce que l'assurance ajoute au TAEG. */
		@JsonProperty
		public BigDecimal tauxAnnuelAssurancePct() {
			return tauxAnnuel(assuranceMensuelle);
		}

		/** Le même calcul pour une autre assurance de ce prêt, en euros par mois. */
		BigDecimal tauxAnnuel(BigDecimal assurance) {
			return CalculCredit.tauxAnnuelAssurance(montant, decalageMois, dureeAns * 12, tauxNominalPct, assurance,
					fraisDossier.add(fraisGarantie));
		}

		int mois() {
			return dureeAns * 12 + decalageMois;
		}

		BigDecimal mensualiteMax() {
			return mensualitePendant == null ? mensualite : mensualite.max(mensualitePendant);
		}

		/** Montants affichés à la cliente ; un montant absent diffère toujours. */
		boolean memesMontants(BigDecimal autreMensualite, BigDecimal autreCout, BigDecimal autreTaeg) {
			return !FinancementDossier.differe(mensualite, autreMensualite) && !FinancementDossier.differe(coutTotal, autreCout)
					&& !FinancementDossier.differe(taegPct, autreTaeg);
		}

		boolean depasseUsure() {
			return taegPct.compareTo(tauxUsurePct) > 0;
		}

	}

	@Id
	@Column(name = "dossier_id")
	private Long dossierId;

	@Column(name = "valide_le", nullable = false)
	private OffsetDateTime valideLe;

	@Embedded
	private Contenu contenu;

	protected PlanFinancement() {
	}

	PlanFinancement(Long dossierId, Contenu contenu, OffsetDateTime valideLe) {
		this.dossierId = dossierId;
		this.contenu = contenu;
		this.valideLe = valideLe;
	}

	public Long getDossierId() {
		return dossierId;
	}

	public OffsetDateTime getValideLe() {
		return valideLe;
	}

	public Contenu getContenu() {
		return contenu;
	}

}
