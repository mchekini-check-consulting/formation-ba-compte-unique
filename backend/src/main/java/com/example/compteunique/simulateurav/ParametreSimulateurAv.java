package com.example.compteunique.simulateurav;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-548 (AV-18) : une version datée des hypothèses et limites du simulateur, jamais modifiée (V65).
@Entity
@Table(schema = "simulateur", name = "parametre_simulateur_av")
class ParametreSimulateurAv {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate debutValidite;

	private BigDecimal rendementUcPrudentPct;

	private BigDecimal rendementUcEquilibrePct;

	private BigDecimal rendementUcDynamiquePct;

	private BigDecimal rendementUcLibrePct;

	private BigDecimal fraisFondsEurosDefautPct;

	private BigDecimal versementInitialMin;

	private BigDecimal versementMax;

	private short dureeMinAns;

	private short dureeMaxAns;

	private BigDecimal rendementMaxPct;

	private BigDecimal fraisMaxPct;

	private BigDecimal fraisVersementMaxPct;

	private boolean valideConformite;

	private OffsetDateTime creeLe;

	protected ParametreSimulateurAv() {
	}

	ParametreSimulateurAv(ParametresSimulateurAv.Valeurs v, OffsetDateTime creeLe) {
		this.debutValidite = v.debutValidite();
		this.rendementUcPrudentPct = v.rendementUcPrudentPct();
		this.rendementUcEquilibrePct = v.rendementUcEquilibrePct();
		this.rendementUcDynamiquePct = v.rendementUcDynamiquePct();
		this.rendementUcLibrePct = v.rendementUcLibrePct();
		this.fraisFondsEurosDefautPct = v.fraisFondsEurosDefautPct();
		this.versementInitialMin = v.versementInitialMin();
		this.versementMax = v.versementMax();
		this.dureeMinAns = (short) v.dureeMinAns();
		this.dureeMaxAns = (short) v.dureeMaxAns();
		this.rendementMaxPct = v.rendementMaxPct();
		this.fraisMaxPct = v.fraisMaxPct();
		this.fraisVersementMaxPct = v.fraisVersementMaxPct();
		this.valideConformite = v.valideConformite();
		this.creeLe = creeLe;
	}

	ParametresSimulateurAv.Valeurs valeurs() {
		return new ParametresSimulateurAv.Valeurs(debutValidite, rendementUcPrudentPct, rendementUcEquilibrePct,
				rendementUcDynamiquePct, rendementUcLibrePct, fraisFondsEurosDefautPct, versementInitialMin, versementMax,
				dureeMinAns, dureeMaxAns, rendementMaxPct, fraisMaxPct, fraisVersementMaxPct, valideConformite);
	}

	LocalDate getDebutValidite() {
		return debutValidite;
	}

}
