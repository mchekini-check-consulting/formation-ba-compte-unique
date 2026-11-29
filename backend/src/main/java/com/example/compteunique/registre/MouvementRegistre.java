package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

// CU-378 (TECH-10) : un mouvement du registre, jamais modifié (V41__registre_des_mouvements.sql, déclencheur en base).
@Entity
@Immutable
@Table(schema = "registre", name = "mouvement")
public class MouvementRegistre {

	/** Nature du mouvement ; REPRISE_TEST : position de test (local, dev et qualif seulement). */
	public enum Type {
		VERSEMENT, RACHAT, ARBITRAGE, ANNULATION, REPRISE_TEST
	}

	/** Entrée (achat) ou sortie (vente). */
	public enum Sens {
		ACHAT, VENTE;

		Sens inverse() {
			return this == ACHAT ? VENTE : ACHAT;
		}
	}

	/** Ce qui bouge : contrat, support, parts et VL (vides pour le fonds en euros), montant, date de valeur. */
	public record Operation(String numeroContrat, String codeSupport, Type type, Sens sens, BigDecimal nombreParts,
			BigDecimal valeurLiquidative, BigDecimal montant, LocalDate dateValeur) {
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID identifiant;

	private String numeroContrat;

	private String codeSupport;

	@Enumerated(EnumType.STRING)
	private Type type;

	@Enumerated(EnumType.STRING)
	private Sens sens;

	private BigDecimal nombreParts;

	private BigDecimal valeurLiquidative;

	private BigDecimal montant;

	private LocalDate dateValeur;

	private UUID mouvementAnnule;

	private UUID evenementOrigine;

	private LocalDate dateMetier;

	private OffsetDateTime enregistreLe;

	protected MouvementRegistre() {
	}

	MouvementRegistre(Operation operation, UUID mouvementAnnule, UUID evenementOrigine, LocalDate dateMetier,
			OffsetDateTime enregistreLe) {
		this.identifiant = UUID.randomUUID();
		this.numeroContrat = operation.numeroContrat();
		this.codeSupport = operation.codeSupport();
		this.type = operation.type();
		this.sens = operation.sens();
		this.nombreParts = operation.nombreParts() == null ? null
				: operation.nombreParts().setScale(6, RoundingMode.UNNECESSARY);
		this.valeurLiquidative = operation.valeurLiquidative();
		this.montant = operation.montant().setScale(2, RoundingMode.UNNECESSARY);
		this.dateValeur = operation.dateValeur();
		this.mouvementAnnule = mouvementAnnule;
		this.evenementOrigine = evenementOrigine;
		this.dateMetier = dateMetier;
		this.enregistreLe = enregistreLe;
	}

	public Long getId() {
		return id;
	}

	public UUID getIdentifiant() {
		return identifiant;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public String getCodeSupport() {
		return codeSupport;
	}

	public Type getType() {
		return type;
	}

	public Sens getSens() {
		return sens;
	}

	/** Vide pour le fonds en euros. */
	public BigDecimal getNombreParts() {
		return nombreParts;
	}

	/** Vide pour le fonds en euros. */
	public BigDecimal getValeurLiquidative() {
		return valeurLiquidative;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public LocalDate getDateValeur() {
		return dateValeur;
	}

	/** MouvementRegistre annulé par celui-ci (type ANNULATION) ; vide sinon. */
	public UUID getMouvementAnnule() {
		return mouvementAnnule;
	}

	public UUID getEvenementOrigine() {
		return evenementOrigine;
	}

	public LocalDate getDateMetier() {
		return dateMetier;
	}

	public OffsetDateTime getEnregistreLe() {
		return enregistreLe;
	}

}
