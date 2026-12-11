package com.example.compteunique.fiscalite;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-545 (PER-26) : une tranche du barème de l'impôt sur le revenu (par part) pour une année de revenus. Elle commence à
// debutEuros ; la tranche suivante de la même année la termine. Modifiable sur /test/parametres.
@Entity
@Table(schema = "fiscalite", name = "bareme_impot")
public class BaremeImpot {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "annee_revenus")
	private int anneeRevenus;

	@Column(name = "debut_euros")
	private int debutEuros;

	private short taux;

	@Column(name = "modifie_le")
	private OffsetDateTime modifieLe;

	protected BaremeImpot() {
	}

	BaremeImpot(int anneeRevenus, int debutEuros, int taux, OffsetDateTime modifieLe) {
		this.anneeRevenus = anneeRevenus;
		this.debutEuros = debutEuros;
		this.taux = (short) taux;
		this.modifieLe = modifieLe;
	}

	public int getAnneeRevenus() {
		return anneeRevenus;
	}

	public int getDebutEuros() {
		return debutEuros;
	}

	public int getTaux() {
		return taux;
	}

	public OffsetDateTime getModifieLe() {
		return modifieLe;
	}

}
