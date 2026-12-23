package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// PER-08 (CU-315) : part déductible d'un versement PER. ESTIME : estimation du récapitulatif, remplacée à chaque
// nouveau récapitulatif ; SIGNE : enregistrée à la signature (date d'encaissement, année de rattachement), définitive.
// CU-569 : seul endroit où les parts et l'économie après remboursement sont calculées ; celles de la signature restent en
// base et ne sont lues qu'ici.
@Entity
@Table(schema = "fiscalite", name = "versement_per")
public class VersementPer {

	static final String ESTIME = "ESTIME";
	static final String SIGNE = "SIGNE";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id")
	private UUID customerId;

	private String origine;

	private String reference;

	@Column(name = "numero_contrat")
	private String numeroContrat;

	private String statut;

	private BigDecimal montant;

	@Column(name = "date_encaissement")
	private LocalDate dateEncaissement;

	private int annee;

	private short compartiment;

	@Column(name = "part_deductible")
	private BigDecimal partDeductible;

	@Column(name = "part_non_deductible")
	private BigDecimal partNonDeductible;

	private Short tmi;

	@Column(name = "plafond_euros")
	private BigDecimal plafondEuros;

	@Column(name = "annee_plafond")
	private Integer anneePlafond;

	@Column(name = "plafond_restant")
	private BigDecimal plafondRestant;

	@Column(name = "economie_estimee")
	private BigDecimal economieEstimee;

	@Column(name = "montant_rembourse")
	private BigDecimal montantRembourse = BigDecimal.ZERO;

	private String motif;

	@Column(name = "calcule_le")
	private OffsetDateTime calculeLe;

	protected VersementPer() {
	}

	VersementPer(UUID customerId, Fiscalite.Origine origine, String reference) {
		this.customerId = customerId;
		this.origine = origine.name();
		this.reference = reference;
		this.statut = ESTIME;
	}

	/** Nouveau calcul (récapitulatif) ou calcul définitif (signature). */
	void calculer(Fiscalite.Estimation e, String numeroContrat, short compartiment, OffsetDateTime le) {
		this.numeroContrat = numeroContrat;
		this.montant = e.montant();
		this.dateEncaissement = e.dateEncaissement();
		this.annee = e.annee();
		this.compartiment = compartiment;
		this.partDeductible = e.partDeductible();
		this.partNonDeductible = e.partNonDeductible();
		this.tmi = e.tmi() == null ? null : e.tmi().shortValue();
		this.plafondEuros = e.plafond();
		this.anneePlafond = e.anneePlafond();
		this.plafondRestant = e.plafondRestant();
		this.economieEstimee = e.economieEstimee();
		this.motif = e.motif() == null ? null : e.motif().name();
		this.calculeLe = le;
	}

	void signer(String numero) {
		if (numero != null) {
			this.numeroContrat = numero;
		}
		this.statut = SIGNE;
	}

	/**
	 * CU-569 : total remboursé, tous ordres confondus ; ne diminue jamais et ne dépasse pas le montant. Vrai s'il change.
	 */
	boolean rembourser(BigDecimal total) {
		BigDecimal nouveau = total.min(montant);
		if (nouveau.compareTo(montantRembourse) <= 0) {
			return false;
		}
		this.montantRembourse = nouveau;
		return true;
	}

	boolean estSigne() {
		return SIGNE.equals(statut);
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public String getOrigine() {
		return origine;
	}

	public String getReference() {
		return reference;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public String getStatut() {
		return statut;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public LocalDate getDateEncaissement() {
		return dateEncaissement;
	}

	public int getAnnee() {
		return annee;
	}

	public short getCompartiment() {
		return compartiment;
	}

	public BigDecimal getMontantRembourse() {
		return montantRembourse;
	}

	/** Après remboursement, qui réduit d'abord la part non déductible (décision PO). */
	public BigDecimal getPartDeductible() {
		return partDeductible.min(montant.subtract(montantRembourse));
	}

	/** Après remboursement. */
	public BigDecimal getPartNonDeductible() {
		return partNonDeductible.subtract(montantRembourse).max(BigDecimal.ZERO);
	}

	public Short getTmi() {
		return tmi;
	}

	public BigDecimal getPlafondEuros() {
		return plafondEuros;
	}

	public Integer getAnneePlafond() {
		return anneePlafond;
	}

	public BigDecimal getPlafondRestant() {
		return plafondRestant;
	}

	/** Après remboursement, avec la TMI de la signature. */
	public BigDecimal getEconomieEstimee() {
		return tmi == null ? economieEstimee : Fiscalite.economie(getPartDeductible(), tmi);
	}

	public String getMotif() {
		return motif;
	}

	public OffsetDateTime getCalculeLe() {
		return calculeLe;
	}

}
