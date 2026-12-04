package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// PER-08 (CU-315) : une saisie du plafond d'épargne retraite et de la TMI, jamais modifiée (historique daté).
@Entity
@Table(schema = "fiscalite", name = "situation_fiscale")
public class SituationFiscale {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id")
	private UUID customerId;

	@Column(name = "plafond_euros")
	private BigDecimal plafondEuros;

	@Column(name = "annee_plafond")
	private int anneePlafond;

	private short tmi;

	@Column(name = "saisie_le")
	private OffsetDateTime saisieLe;

	protected SituationFiscale() {
	}

	SituationFiscale(UUID customerId, BigDecimal plafondEuros, int anneePlafond, int tmi, OffsetDateTime saisieLe) {
		this.customerId = customerId;
		this.plafondEuros = plafondEuros;
		this.anneePlafond = anneePlafond;
		this.tmi = (short) tmi;
		this.saisieLe = saisieLe;
	}

	public Long getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public BigDecimal getPlafondEuros() {
		return plafondEuros;
	}

	public int getAnneePlafond() {
		return anneePlafond;
	}

	public int getTmi() {
		return tmi;
	}

	public OffsetDateTime getSaisieLe() {
		return saisieLe;
	}

}
