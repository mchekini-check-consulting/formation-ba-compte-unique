package com.example.compteunique.recette;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-494 : résultat choisi pour le prochain contrôle gel des avoirs / PPE d'une cliente.
@Entity
@Table(schema = "recette", name = "scenario_controle")
public class ScenarioControle {

	@Id
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	private ResultatControleTest resultat;

	private OffsetDateTime choisiLe;

	protected ScenarioControle() {
	}

	ScenarioControle(UUID customerId, ResultatControleTest resultat, OffsetDateTime choisiLe) {
		this.customerId = customerId;
		this.resultat = resultat;
		this.choisiLe = choisiLe;
	}

	public ResultatControleTest getResultat() {
		return resultat;
	}

}
