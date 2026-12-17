package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-549 (AV-19) : une version datée de la fiscalité d'un rachat total d'assurance vie, jamais modifiée (V65).
@Entity
@Table(schema = "fiscalite", name = "parametre_fiscal_av")
class ParametreFiscalAv {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate debutValidite;

	private BigDecimal tauxForfaitairePct;

	private BigDecimal tauxReduitPct;

	private BigDecimal abattementSeul;

	private BigDecimal abattementCouple;

	private BigDecimal seuilVersements;

	private BigDecimal tauxPrelevementsSociauxPct;

	private short ancienneteAns;

	private OffsetDateTime creeLe;

	protected ParametreFiscalAv() {
	}

	ParametreFiscalAv(FiscaliteAssuranceVie.Valeurs v, OffsetDateTime creeLe) {
		this.debutValidite = v.debutValidite();
		this.tauxForfaitairePct = v.tauxForfaitairePct();
		this.tauxReduitPct = v.tauxReduitPct();
		this.abattementSeul = v.abattementSeul();
		this.abattementCouple = v.abattementCouple();
		this.seuilVersements = v.seuilVersements();
		this.tauxPrelevementsSociauxPct = v.tauxPrelevementsSociauxPct();
		this.ancienneteAns = (short) v.ancienneteAns();
		this.creeLe = creeLe;
	}

	FiscaliteAssuranceVie.Valeurs valeurs() {
		return new FiscaliteAssuranceVie.Valeurs(debutValidite, tauxForfaitairePct, tauxReduitPct, abattementSeul,
				abattementCouple, seuilVersements, tauxPrelevementsSociauxPct, ancienneteAns);
	}

	LocalDate getDebutValidite() {
		return debutValidite;
	}

}
