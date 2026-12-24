package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-590 : honoraires du notaire, TVA et contribution d'un département d'outre-mer, datés (V75). Jamais modifiés.
@Entity
@Table(schema = "credit", name = "tarif_outre_mer")
public class TarifOutreMer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 3)
	private String departement;

	@Column(name = "majoration_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal majorationPct;

	@Column(name = "tva_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tvaPct;

	@Column(name = "contribution_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal contributionPct;

	@Column(name = "date_debut", nullable = false)
	private LocalDate dateDebut;

	@Column(name = "date_fin")
	private LocalDate dateFin;

	@Column(nullable = false, length = 200)
	private String source;

	protected TarifOutreMer() {
	}

	@SuppressWarnings("java:S107")
	TarifOutreMer(String departement, BigDecimal majorationPct, BigDecimal tvaPct, BigDecimal contributionPct,
			LocalDate dateDebut, LocalDate dateFin, String source) {
		this.departement = departement;
		this.majorationPct = majorationPct;
		this.tvaPct = tvaPct;
		this.contributionPct = contributionPct;
		this.dateDebut = dateDebut;
		this.dateFin = dateFin;
		this.source = source;
	}

	public BigDecimal getMajorationPct() {
		return majorationPct;
	}

	public BigDecimal getTvaPct() {
		return tvaPct;
	}

	public BigDecimal getContributionPct() {
		return contributionPct;
	}

	public LocalDate getDateFin() {
		return dateFin;
	}

}
