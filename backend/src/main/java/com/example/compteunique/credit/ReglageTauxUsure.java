package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-374 : taux d'usure de test en vigueur (db/migration/V56__taux_usure_test.sql). Une seule ligne, id = 1.
@Entity
@Table(schema = "credit", name = "reglage_taux_usure")
class ReglageTauxUsure {

	static final short ID_UNIQUE = 1;

	@Id
	private Short id;

	@Column(name = "taux_pct", nullable = false, precision = 5, scale = 2)
	private BigDecimal tauxPct;

	@Column(name = "modifie_le", nullable = false)
	private OffsetDateTime modifieLe;

	protected ReglageTauxUsure() {
		this.id = ID_UNIQUE;
	}

	BigDecimal getTauxPct() {
		return tauxPct;
	}

	void fixer(BigDecimal taux, OffsetDateTime le) {
		this.tauxPct = taux;
		this.modifieLe = le;
	}

}
