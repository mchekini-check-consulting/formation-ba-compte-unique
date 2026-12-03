package com.example.compteunique.execution;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.execution.ExecutionDesOrdres.Jambe;
import com.example.compteunique.ordres.TypeOrdre;

// CU-377 : exécution d'un ordre dans un sens (VL utilisée, sa date, parts, montant réel).
@Entity
@Table(schema = "execution", name = "execution_ordre")
class ExecutionOrdre {

	@Id
	private UUID id;

	private Long executionId;

	private UUID ordreId;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private Produit produit;

	@Enumerated(EnumType.STRING)
	private TypeOrdre typeOrdre;

	@Enumerated(EnumType.STRING)
	private Sens sens;

	private String codeSupport;

	private BigDecimal valeurLiquidative;

	private LocalDate dateVl;

	private BigDecimal nombreParts;

	private BigDecimal montant;

	private LocalDate dateValeur;

	private Long ordreNetId;

	private UUID evenementId;

	private OffsetDateTime executeLe;

	protected ExecutionOrdre() {
	}

	ExecutionOrdre(UUID id, Long executionId, Jambe jambe, Produit produit, Long ordreNetId, UUID evenementId,
			OffsetDateTime le) {
		this.id = id;
		this.executionId = executionId;
		this.ordreId = jambe.ordre().id();
		this.numeroContrat = jambe.ordre().numeroContrat();
		this.produit = produit;
		this.typeOrdre = jambe.ordre().type();
		this.sens = jambe.sens();
		this.codeSupport = jambe.support();
		this.valeurLiquidative = jambe.valeurLiquidative();
		this.dateVl = jambe.dateVl();
		this.nombreParts = jambe.parts();
		this.montant = jambe.montant();
		this.dateValeur = jambe.dateValeur();
		this.ordreNetId = ordreNetId;
		this.evenementId = evenementId;
		this.executeLe = le;
	}

	UUID getOrdreId() {
		return ordreId;
	}

	UUID getEvenementId() {
		return evenementId;
	}

	String getNumeroContrat() {
		return numeroContrat;
	}

	Produit getProduit() {
		return produit;
	}

	TypeOrdre getTypeOrdre() {
		return typeOrdre;
	}

	Sens getSens() {
		return sens;
	}

	String getCodeSupport() {
		return codeSupport;
	}

	BigDecimal getValeurLiquidative() {
		return valeurLiquidative;
	}

	LocalDate getDateVl() {
		return dateVl;
	}

	BigDecimal getNombreParts() {
		return nombreParts;
	}

	BigDecimal getMontant() {
		return montant;
	}

	LocalDate getDateValeur() {
		return dateValeur;
	}

}
