package com.example.compteunique.execution;

import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;

// CU-377 : réponse simulée de la société de gestion (une seule ligne, id = 1).
@Entity
@Table(schema = "execution", name = "scenario_societe_gestion")
class ScenarioSocieteGestion {

	static final short ID_UNIQUE = 1;

	@Id
	private Short id = ID_UNIQUE;

	@Enumerated(EnumType.STRING)
	private ReponseSimulee reponse;

	private String codeIsin;

	private OffsetDateTime modifieLe;

	protected ScenarioSocieteGestion() {
	}

	void choisir(ReponseSimulee nouvelle, String isin, OffsetDateTime le) {
		this.reponse = nouvelle;
		this.codeIsin = isin;
		this.modifieLe = le;
	}

	ReponseSimulee getReponse() {
		return reponse;
	}

	String getCodeIsin() {
		return codeIsin;
	}

}
