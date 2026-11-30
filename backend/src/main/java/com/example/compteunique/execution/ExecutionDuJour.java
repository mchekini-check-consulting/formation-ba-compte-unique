package com.example.compteunique.execution;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-377 : exécution des ordres d'une date métier (une seule par date, V40__execution_des_ordres.sql).
@Entity
@Table(schema = "execution", name = "execution_du_jour")
class ExecutionDuJour {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate dateMetier;

	private UUID evenementId;

	private OffsetDateTime debut;

	private OffsetDateTime fin;

	private int executes;

	private int rejetes;

	private int restesEnCours;

	protected ExecutionDuJour() {
	}

	void terminer(int nbExecutes, int nbRejetes, int nbEnCours, OffsetDateTime le) {
		this.executes = nbExecutes;
		this.rejetes = nbRejetes;
		this.restesEnCours = nbEnCours;
		this.fin = le;
	}

	Long getId() {
		return id;
	}

	LocalDate getDateMetier() {
		return dateMetier;
	}

	OffsetDateTime getDebut() {
		return debut;
	}

	OffsetDateTime getFin() {
		return fin;
	}

	int getExecutes() {
		return executes;
	}

	int getRejetes() {
		return rejetes;
	}

	int getRestesEnCours() {
		return restesEnCours;
	}

}
