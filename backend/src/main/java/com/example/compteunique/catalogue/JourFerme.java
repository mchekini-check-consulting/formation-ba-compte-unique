package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// TECH-18 : un jour non ouvré du calendrier (fermeture de la Bourse de Paris), en plus des samedis et dimanches.
@Entity
@Table(schema = "catalogue", name = "jour_non_ouvre")
class JourFerme {

	static final int LIBELLE_LONGUEUR_MAX = 60;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate jour;

	private String libelle;

	private OffsetDateTime modifieLe;

	protected JourFerme() {
	}

	JourFerme(LocalDate jour, String libelle, OffsetDateTime modifieLe) {
		this.jour = jour;
		this.libelle = libelle;
		this.modifieLe = modifieLe;
	}

	LocalDate getJour() {
		return jour;
	}

	String getLibelle() {
		return libelle;
	}

	OffsetDateTime getModifieLe() {
		return modifieLe;
	}

}
