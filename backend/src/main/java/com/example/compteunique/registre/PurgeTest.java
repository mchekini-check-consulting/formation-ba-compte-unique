package com.example.compteunique.registre;

import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-378 (décision PO D10) : trace d'une purge de test (date, contrats, nombre de mouvements).
@Entity
@Table(schema = "registre", name = "purge_test")
class PurgeTest {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private OffsetDateTime purgeLe;

	private String contrats;

	private int mouvements;

	protected PurgeTest() {
	}

	PurgeTest(OffsetDateTime purgeLe, String contrats, int mouvements) {
		this.purgeLe = purgeLe;
		this.contrats = contrats;
		this.mouvements = mouvements;
	}

	OffsetDateTime getPurgeLe() {
		return purgeLe;
	}

	String getContrats() {
		return contrats;
	}

	int getMouvements() {
		return mouvements;
	}

}
