package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-355 : une simulation de crédit calculée pour une cliente connectée (ajout seul, V57).
@Entity
@Table(schema = "credit", name = "simulation")
public class SimulationCredit {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal montant;

	@Column(name = "duree_mois", nullable = false)
	private int dureeMois;

	@Column(name = "taux_nominal_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxNominalPct;

	@Column(name = "taux_assurance_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxAssurancePct;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal mensualite;

	@Column(name = "taeg_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal taegPct;

	@Column(name = "cout_total", nullable = false, precision = 12, scale = 2)
	private BigDecimal coutTotal;

	@Column(name = "taux_endettement_pct", precision = 7, scale = 2)
	private BigDecimal tauxEndettementPct;

	@Column(name = "simulee_le", nullable = false)
	private OffsetDateTime simuleeLe;

	protected SimulationCredit() {
	}

	@SuppressWarnings("java:S107")
	SimulationCredit(UUID customerId, BigDecimal montant, int dureeMois, TauxCredit.Taux taux, BigDecimal mensualite,
			BigDecimal taegPct, BigDecimal coutTotal, BigDecimal tauxEndettementPct, OffsetDateTime simuleeLe) {
		this.customerId = customerId;
		this.montant = montant;
		this.dureeMois = dureeMois;
		this.tauxNominalPct = taux.tauxNominalPct();
		this.tauxAssurancePct = taux.tauxAssurancePct();
		this.mensualite = mensualite;
		this.taegPct = taegPct;
		this.coutTotal = coutTotal;
		this.tauxEndettementPct = tauxEndettementPct;
		this.simuleeLe = simuleeLe;
	}

	public Long getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public int getDureeMois() {
		return dureeMois;
	}

	public BigDecimal getTauxNominalPct() {
		return tauxNominalPct;
	}

	public BigDecimal getTauxAssurancePct() {
		return tauxAssurancePct;
	}

	public BigDecimal getCoutTotal() {
		return coutTotal;
	}

	public BigDecimal getMensualite() {
		return mensualite;
	}

	public BigDecimal getTaegPct() {
		return taegPct;
	}

	public BigDecimal getTauxEndettementPct() {
		return tauxEndettementPct;
	}

	public OffsetDateTime getSimuleeLe() {
		return simuleeLe;
	}

}
