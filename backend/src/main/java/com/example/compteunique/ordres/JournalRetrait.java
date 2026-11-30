package com.example.compteunique.ordres;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.ordres.RetraitNonDebites.Detail;

// Décision PO du 30/11/2026 : trace d'un retrait de versements non débités.
@Entity
@Table(schema = "ordres", name = "journal_retrait")
class JournalRetrait {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private String numeroContrat;

	private int gardes;

	private BigDecimal montantGarde;

	private int retires;

	private BigDecimal montantRetire;

	private OffsetDateTime retireLe;

	protected JournalRetrait() {
	}

	JournalRetrait(Detail detail, OffsetDateTime retireLe) {
		this.numeroContrat = detail.numeroContrat();
		this.gardes = detail.gardes();
		this.montantGarde = detail.montantGarde();
		this.retires = detail.retires();
		this.montantRetire = detail.montantRetire();
		this.retireLe = retireLe;
	}

	String getNumeroContrat() {
		return numeroContrat;
	}

	int getGardes() {
		return gardes;
	}

	BigDecimal getMontantGarde() {
		return montantGarde;
	}

	int getRetires() {
		return retires;
	}

	BigDecimal getMontantRetire() {
		return montantRetire;
	}

	OffsetDateTime getRetireLe() {
		return retireLe;
	}

}
