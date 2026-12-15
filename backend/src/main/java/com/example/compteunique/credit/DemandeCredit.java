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

// CU-366 : une demande de crédit, une par simulation (V60). Statut DEMANDEE, ou REFUSEE avec son motif.
@Entity
@Table(schema = "credit", name = "demande_credit")
public class DemandeCredit {

	static final String DEMANDEE = "DEMANDEE";
	static final String REFUSEE = "REFUSEE";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Column(name = "simulation_id", nullable = false, unique = true)
	private long simulationId;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal montant;

	@Column(name = "duree_mois", nullable = false)
	private int dureeMois;

	@Column(nullable = false, length = 20)
	private String statut;

	@Column(length = 100)
	private String motif;

	@Column(name = "demandee_le", nullable = false)
	private OffsetDateTime demandeeLe;

	protected DemandeCredit() {
	}

	@SuppressWarnings("java:S107")
	DemandeCredit(UUID customerId, long simulationId, BigDecimal montant, int dureeMois, String statut, String motif,
			OffsetDateTime demandeeLe) {
		this.customerId = customerId;
		this.simulationId = simulationId;
		this.montant = montant;
		this.dureeMois = dureeMois;
		this.statut = statut;
		this.motif = motif;
		this.demandeeLe = demandeeLe;
	}

	public Long getId() {
		return id;
	}

	public long getSimulationId() {
		return simulationId;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public int getDureeMois() {
		return dureeMois;
	}

	public String getStatut() {
		return statut;
	}

	public String getMotif() {
		return motif;
	}

	public OffsetDateTime getDemandeeLe() {
		return demandeeLe;
	}

}
