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
	static final String ACCEPTEE = "ACCEPTEE";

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

	// CU-367 (V62) : décision et montants retenus.
	@Column(name = "revenus_nets", precision = 12, scale = 2)
	private BigDecimal revenusNets;

	@Column(name = "loyer_ou_credit_immo", precision = 12, scale = 2)
	private BigDecimal loyerOuCreditImmobilier;

	@Column(name = "credits_en_cours", precision = 12, scale = 2)
	private BigDecimal creditsEnCours;

	@Column(precision = 12, scale = 2)
	private BigDecimal mensualite;

	@Column(name = "taux_endettement", precision = 9, scale = 2)
	private BigDecimal tauxEndettement;

	@Column(name = "seuil_endettement", precision = 5, scale = 2)
	private BigDecimal seuilEndettement;

	@Column(name = "banque_de_france", length = 30)
	private String banqueDeFrance;

	@Column(name = "decidee_le")
	private OffsetDateTime decideeLe;

	@Column(name = "explication_demandee_le")
	private OffsetDateTime explicationDemandeeLe;

	protected DemandeCredit() {
	}

	/** CU-367 : montants retenus, taux calculé et seuil appliqué ; puis accepter() ou refuser(). */
	void retenir(BudgetCliente.Budget budget, BigDecimal mensualite, BigDecimal tauxEndettement,
			BigDecimal seuilEndettement, String banqueDeFrance) {
		this.revenusNets = budget.revenusNets();
		this.loyerOuCreditImmobilier = budget.loyerOuCreditImmobilier();
		this.creditsEnCours = budget.creditsEnCours();
		this.mensualite = mensualite;
		this.tauxEndettement = tauxEndettement;
		this.seuilEndettement = seuilEndettement;
		this.banqueDeFrance = banqueDeFrance;
	}

	void accepter(OffsetDateTime le) {
		statut = ACCEPTEE;
		motif = null;
		decideeLe = le;
	}

	void refuser(String motifRefus, OffsetDateTime le) {
		statut = REFUSEE;
		motif = motifRefus;
		decideeLe = le;
	}

	void explicationDemandee(OffsetDateTime le) {
		explicationDemandeeLe = le;
	}

	public BigDecimal getRevenusNets() {
		return revenusNets;
	}

	public BigDecimal getLoyerOuCreditImmobilier() {
		return loyerOuCreditImmobilier;
	}

	public BigDecimal getCreditsEnCours() {
		return creditsEnCours;
	}

	public BigDecimal getMensualite() {
		return mensualite;
	}

	public BigDecimal getTauxEndettement() {
		return tauxEndettement;
	}

	public BigDecimal getSeuilEndettement() {
		return seuilEndettement;
	}

	public String getBanqueDeFrance() {
		return banqueDeFrance;
	}

	public OffsetDateTime getDecideeLe() {
		return decideeLe;
	}

	public OffsetDateTime getExplicationDemandeeLe() {
		return explicationDemandeeLe;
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
