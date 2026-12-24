package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-590 : taux daté de la taxe d'un département sur un logement ancien (V75). Jamais modifié.
@Entity
@Table(schema = "credit", name = "taux_departement")
public class TauxDepartement {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 3)
	private String departement;

	@Column(name = "taux_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxPct;

	@Column(name = "date_debut", nullable = false)
	private LocalDate dateDebut;

	@Column(name = "date_fin")
	private LocalDate dateFin;

	@Column(nullable = false, length = 200)
	private String source;

	protected TauxDepartement() {
	}

	TauxDepartement(String departement, BigDecimal tauxPct, LocalDate dateDebut, LocalDate dateFin, String source) {
		this.departement = departement;
		this.tauxPct = tauxPct;
		this.dateDebut = dateDebut;
		this.dateFin = dateFin;
		this.source = source;
	}

	public BigDecimal getTauxPct() {
		return tauxPct;
	}

	public LocalDate getDateFin() {
		return dateFin;
	}

}
