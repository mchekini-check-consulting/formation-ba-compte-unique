package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-619 : prochaine réponse simulée de l'assureur à une cliente (V83). */
@Entity
@Table(schema = "recette", name = "scenario_assureur")
public class ScenarioAssureur {

	@Id
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	private Decision reponse;

	@Column(name = "nouveau_tarif", precision = 5, scale = 2)
	private BigDecimal nouveauTarif;

	private OffsetDateTime choisiLe;

	protected ScenarioAssureur() {
	}

	ScenarioAssureur(UUID customerId, Reponse reponse, OffsetDateTime choisiLe) {
		this.customerId = customerId;
		this.reponse = reponse.decision();
		this.nouveauTarif = reponse.nouveauTarifPct();
		this.choisiLe = choisiLe;
	}

	Reponse getReponse() {
		return new Reponse(reponse, nouveauTarif);
	}

}
