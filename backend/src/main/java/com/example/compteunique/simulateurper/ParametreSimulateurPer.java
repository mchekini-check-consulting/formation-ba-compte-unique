package com.example.compteunique.simulateurper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-555 à CU-557 : une version datée des hypothèses et limites du simulateur PER, jamais modifiée (V66).
@Entity
@Table(schema = "simulateur", name = "parametre_simulateur_per")
class ParametreSimulateurPer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate debutValidite;

	private BigDecimal rendementUcPrudentPct;

	private BigDecimal rendementUcEquilibrePct;

	private BigDecimal rendementUcDynamiquePct;

	private BigDecimal rendementUcLibrePct;

	private String tauxConversionParAge;

	private short ageActuelMin;

	private short ageActuelMax;

	private short ageDepartMin;

	private short ageDepartMax;

	private short ageDepartDefaut;

	private BigDecimal versementMax;

	private BigDecimal rendementMaxPct;

	private BigDecimal fraisMaxPct;

	private BigDecimal fraisVersementMaxPct;

	private boolean valideConformite;

	private OffsetDateTime creeLe;

	protected ParametreSimulateurPer() {
	}

	ParametreSimulateurPer(ParametresSimulateurPer.Valeurs v, OffsetDateTime creeLe) {
		this.debutValidite = v.debutValidite();
		this.rendementUcPrudentPct = v.rendementUcPrudentPct();
		this.rendementUcEquilibrePct = v.rendementUcEquilibrePct();
		this.rendementUcDynamiquePct = v.rendementUcDynamiquePct();
		this.rendementUcLibrePct = v.rendementUcLibrePct();
		this.tauxConversionParAge = v.tauxConversionParAge();
		this.ageActuelMin = (short) v.ageActuelMin();
		this.ageActuelMax = (short) v.ageActuelMax();
		this.ageDepartMin = (short) v.ageDepartMin();
		this.ageDepartMax = (short) v.ageDepartMax();
		this.ageDepartDefaut = (short) v.ageDepartDefaut();
		this.versementMax = v.versementMax();
		this.rendementMaxPct = v.rendementMaxPct();
		this.fraisMaxPct = v.fraisMaxPct();
		this.fraisVersementMaxPct = v.fraisVersementMaxPct();
		this.valideConformite = v.valideConformite();
		this.creeLe = creeLe;
	}

	ParametresSimulateurPer.Valeurs valeurs() {
		return new ParametresSimulateurPer.Valeurs(debutValidite, rendementUcPrudentPct, rendementUcEquilibrePct,
				rendementUcDynamiquePct, rendementUcLibrePct, tauxConversionParAge, ageActuelMin, ageActuelMax,
				ageDepartMin, ageDepartMax, ageDepartDefaut, versementMax, rendementMaxPct, fraisMaxPct, fraisVersementMaxPct,
				valideConformite);
	}

	LocalDate getDebutValidite() {
		return debutValidite;
	}

}
