package com.example.compteunique.registre;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-378 : journée d'exécution ; son instantané attend tous les mouvements annoncés.
@Entity
@Table(schema = "registre", name = "journee")
class Journee {

	@Id
	private LocalDate dateMetier;

	private int mouvementsAttendus;

	private OffsetDateTime calculeeLe;

	private Long dernierMouvementId;

	protected Journee() {
	}

	Journee(LocalDate dateMetier, int mouvementsAttendus) {
		this.dateMetier = dateMetier;
		this.mouvementsAttendus = mouvementsAttendus;
	}

	void calculer(long dernierMouvement, OffsetDateTime le) {
		this.dernierMouvementId = dernierMouvement;
		this.calculeeLe = le;
	}

	boolean estCalculee() {
		return calculeeLe != null;
	}

	LocalDate getDateMetier() {
		return dateMetier;
	}

	int getMouvementsAttendus() {
		return mouvementsAttendus;
	}

	OffsetDateTime getCalculeeLe() {
		return calculeeLe;
	}

	Long getDernierMouvementId() {
		return dernierMouvementId;
	}

}
