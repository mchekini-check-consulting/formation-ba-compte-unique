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

// CU-363 : une déclaration de revenus, charges et crédits en cours (montants mensuels, ajout seul, V58).
@Entity
@Table(schema = "credit", name = "situation_financiere")
public class SituationFinanciere {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Column(name = "revenus_nets", nullable = false, precision = 12, scale = 2)
	private BigDecimal revenusNets;

	@Column(name = "loyer_ou_credit_immobilier", nullable = false, precision = 12, scale = 2)
	private BigDecimal loyerOuCreditImmobilier;

	@Column(name = "credits_en_cours", nullable = false, precision = 12, scale = 2)
	private BigDecimal creditsEnCours;

	@Column(name = "declaree_le", nullable = false)
	private OffsetDateTime declareeLe;

	protected SituationFinanciere() {
	}

	SituationFinanciere(UUID customerId, BudgetCliente.Budget budget, OffsetDateTime declareeLe) {
		this.customerId = customerId;
		this.revenusNets = budget.revenusNets();
		this.loyerOuCreditImmobilier = budget.loyerOuCreditImmobilier();
		this.creditsEnCours = budget.creditsEnCours();
		this.declareeLe = declareeLe;
	}

	public Long getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	BudgetCliente.Budget budget() {
		return new BudgetCliente.Budget(revenusNets, loyerOuCreditImmobilier, creditsEnCours);
	}

	public OffsetDateTime getDeclareeLe() {
		return declareeLe;
	}

}
