package com.example.compteunique.credit;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.example.compteunique.credit.Antivirus.Resultat;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-619 : résultat choisi pour le prochain contrôle antivirus simulé d'une cliente (V80). */
@Entity
@Table(schema = "recette", name = "scenario_antivirus")
public class ScenarioAntivirus {

	@Id
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	private Resultat resultat;

	private OffsetDateTime choisiLe;

	protected ScenarioAntivirus() {
	}

	ScenarioAntivirus(UUID customerId, Resultat resultat, OffsetDateTime choisiLe) {
		this.customerId = customerId;
		this.resultat = resultat;
		this.choisiLe = choisiLe;
	}

	public Resultat getResultat() {
		return resultat;
	}

}
