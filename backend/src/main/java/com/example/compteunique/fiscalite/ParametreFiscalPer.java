package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-555 à CU-557 : une version datée de la fiscalité du PER, jamais modifiée (V66).
@Entity
@Table(schema = "fiscalite", name = "parametre_fiscal_per")
class ParametreFiscalPer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate debutValidite;

	private String passParAnnee;

	private String reportParAnneePlafond;

	private BigDecimal tauxPlafondPct;

	private BigDecimal passMax;

	private short ageLimiteDeduction;

	private BigDecimal tauxForfaitairePct;

	private BigDecimal tauxPrelevementsSociauxPct;

	private BigDecimal abattementRentePct;

	private String fractionRenteParAge;

	private OffsetDateTime creeLe;

	protected ParametreFiscalPer() {
	}

	ParametreFiscalPer(FiscalitePer.Valeurs v, OffsetDateTime creeLe) {
		this.debutValidite = v.debutValidite();
		this.passParAnnee = v.passParAnnee();
		this.reportParAnneePlafond = v.reportParAnneePlafond();
		this.tauxPlafondPct = v.tauxPlafondPct();
		this.passMax = v.passMax();
		this.ageLimiteDeduction = (short) v.ageLimiteDeduction();
		this.tauxForfaitairePct = v.tauxForfaitairePct();
		this.tauxPrelevementsSociauxPct = v.tauxPrelevementsSociauxPct();
		this.abattementRentePct = v.abattementRentePct();
		this.fractionRenteParAge = v.fractionRenteParAge();
		this.creeLe = creeLe;
	}

	FiscalitePer.Valeurs valeurs() {
		return new FiscalitePer.Valeurs(debutValidite, passParAnnee, reportParAnneePlafond, tauxPlafondPct, passMax,
				ageLimiteDeduction, tauxForfaitairePct, tauxPrelevementsSociauxPct, abattementRentePct,
				fractionRenteParAge);
	}

	LocalDate getDebutValidite() {
		return debutValidite;
	}

}
