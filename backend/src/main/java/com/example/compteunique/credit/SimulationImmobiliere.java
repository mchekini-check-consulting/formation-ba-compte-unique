package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.example.compteunique.credit.SimulateurImmobilier.Garantie;
import com.example.compteunique.credit.SimulateurImmobilier.OrigineFrais;
import com.example.compteunique.credit.SimulateurImmobilier.Projet;
import com.example.compteunique.credit.SimulateurImmobilier.Resultat;
import com.example.compteunique.credit.SimulateurImmobilier.TypeBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-589 : une simulation de prêt immobilier d'une cliente connectée (ajout seul, V74), avec les taux et frais utilisés.
@Entity
@Table(schema = "credit", name = "simulation_immobiliere")
public class SimulationImmobiliere {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	@Column(name = "type_bien", nullable = false, length = 20)
	private TypeBien typeBien;

	@Enumerated(EnumType.STRING)
	@Column(name = "usage_bien", nullable = false, length = 30)
	private UsageBien usageBien;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal prix;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal travaux;

	@Column(name = "frais_achat", nullable = false, precision = 12, scale = 2)
	private BigDecimal fraisAchat;

	// CU-590 (V76) : vides pour les simulations d'avant.
	@Column(name = "frais_agence", precision = 12, scale = 2)
	private BigDecimal fraisAgence;

	@Column(name = "frais_notaire", precision = 12, scale = 2)
	private BigDecimal fraisNotaire;

	@Enumerated(EnumType.STRING)
	@Column(name = "frais_notaire_origine", length = 10)
	private OrigineFrais fraisNotaireOrigine;

	@Column(length = 3)
	private String departement;

	@Column(name = "taux_taxes_pct", precision = 7, scale = 5)
	private BigDecimal tauxTaxesPct;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private Garantie garantie;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal apport;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal montant;

	@Column(name = "duree_ans", nullable = false)
	private int dureeAns;

	@Column(name = "taux_nominal_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxNominalPct;

	@Column(name = "taux_assurance_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxAssurancePct;

	@Column(name = "frais_dossier", nullable = false, precision = 12, scale = 2)
	private BigDecimal fraisDossier;

	@Column(name = "frais_garantie", nullable = false, precision = 12, scale = 2)
	private BigDecimal fraisGarantie;

	@Column(name = "taux_usure_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxUsurePct;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal mensualite;

	@Column(name = "taeg_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal taegPct;

	@Column(name = "cout_total", nullable = false, precision = 12, scale = 2)
	private BigDecimal coutTotal;

	@Column(name = "cout_interets", nullable = false, precision = 12, scale = 2)
	private BigDecimal coutInterets;

	@Column(name = "cout_assurance", nullable = false, precision = 12, scale = 2)
	private BigDecimal coutAssurance;

	@Column(name = "taux_effort_pct", precision = 12, scale = 2)
	private BigDecimal tauxEffortPct;

	@Column(name = "seuil_effort_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal seuilEffortPct;

	@Column(name = "simulee_le", nullable = false)
	private OffsetDateTime simuleeLe;

	protected SimulationImmobiliere() {
	}

	SimulationImmobiliere(UUID customerId, Projet projet, Resultat r, OffsetDateTime simuleeLe) {
		this.customerId = customerId;
		this.typeBien = projet.typeBien();
		this.usageBien = projet.usage();
		this.prix = projet.prix();
		this.travaux = projet.travaux();
		this.fraisAchat = projet.fraisAgence().add(r.fraisNotaire());
		this.fraisAgence = projet.fraisAgence();
		this.fraisNotaire = r.fraisNotaire();
		this.fraisNotaireOrigine = r.estimation() == null ? OrigineFrais.SAISIS : OrigineFrais.ESTIMES;
		this.departement = projet.typeBien() == TypeBien.ANCIEN ? projet.departement() : null;
		this.tauxTaxesPct = r.estimation() == null ? null : r.estimation().tauxTaxesPct();
		this.garantie = r.garantie();
		this.apport = projet.apport();
		this.montant = r.montant();
		this.dureeAns = r.dureeAns();
		this.tauxNominalPct = r.tauxNominalPct();
		this.tauxAssurancePct = r.tauxAssurancePct();
		this.fraisDossier = r.fraisDossier();
		this.fraisGarantie = r.fraisGarantie();
		this.tauxUsurePct = r.tauxUsurePct();
		this.mensualite = r.mensualite();
		this.taegPct = r.taegPct();
		this.coutTotal = r.coutTotal();
		this.coutInterets = r.coutInterets();
		this.coutAssurance = r.coutAssurance();
		this.tauxEffortPct = r.tauxEffortPct();
		this.seuilEffortPct = r.seuilEffortPct();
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

	TypeBien getTypeBien() {
		return typeBien;
	}

	UsageBien getUsageBien() {
		return usageBien;
	}

	String getDepartement() {
		return departement;
	}

	BigDecimal getPrix() {
		return prix;
	}

	BigDecimal getTravaux() {
		return travaux;
	}

	BigDecimal getFraisAgence() {
		return fraisAgence;
	}

	BigDecimal getFraisNotaire() {
		return fraisNotaire;
	}

	OrigineFrais getFraisNotaireOrigine() {
		return fraisNotaireOrigine;
	}

	BigDecimal getApport() {
		return apport;
	}

	int getDureeAns() {
		return dureeAns;
	}

	OffsetDateTime getSimuleeLe() {
		return simuleeLe;
	}

	public BigDecimal getTauxUsurePct() {
		return tauxUsurePct;
	}

	public BigDecimal getTaegPct() {
		return taegPct;
	}

	public BigDecimal getTauxEffortPct() {
		return tauxEffortPct;
	}

}
