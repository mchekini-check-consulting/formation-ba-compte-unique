package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.registre.CalculPositions.Position;

// CU-378 : position d'un contrat sur un support, à une date métier.
@Entity
@Table(schema = "registre", name = "instantane_position")
class InstantanePosition {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private LocalDate dateMetier;

	private String numeroContrat;

	private String codeSupport;

	private BigDecimal nombreParts;

	private BigDecimal prixMoyen;

	private BigDecimal montant;

	protected InstantanePosition() {
	}

	InstantanePosition(LocalDate dateMetier, String numeroContrat, Position position) {
		this.dateMetier = dateMetier;
		this.numeroContrat = numeroContrat;
		this.codeSupport = position.codeSupport();
		this.nombreParts = position.nombreParts();
		this.prixMoyen = position.prixMoyen();
		this.montant = position.montant();
	}

	Position position() {
		return new Position(codeSupport, nombreParts, prixMoyen, montant);
	}

	String getNumeroContrat() {
		return numeroContrat;
	}

}
