package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-355 : taux du crédit de test en vigueur (db/migration/V57__simulations_credit.sql). Une seule ligne, id = 1.
@Entity
@Table(schema = "credit", name = "reglage_taux_credit")
class ReglageTauxCredit {

	static final short ID_UNIQUE = 1;

	@Id
	private Short id;

	@Column(name = "taux_nominal_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxNominalPct;

	@Column(name = "taux_assurance_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxAssurancePct;

	@Column(name = "modifie_le", nullable = false)
	private OffsetDateTime modifieLe;

	protected ReglageTauxCredit() {
		this.id = ID_UNIQUE;
	}

	BigDecimal getTauxNominalPct() {
		return tauxNominalPct;
	}

	BigDecimal getTauxAssurancePct() {
		return tauxAssurancePct;
	}

	void fixer(BigDecimal nominal, BigDecimal assurance, OffsetDateTime le) {
		this.tauxNominalPct = nominal;
		this.tauxAssurancePct = assurance;
		this.modifieLe = le;
	}

}
