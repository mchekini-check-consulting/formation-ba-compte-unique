package com.example.compteunique.tarifs;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-529 : un taux de frais enregistré avec le contrat, jamais modifié ; vide : non renseigné.
@Entity
@Table(schema = "tarifs", name = "taux_contrat")
public class TauxContrat {

	public enum Origine {
		SOUSCRIPTION, REPRISE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private TypeFrais typeFrais;

	private BigDecimal tauxPct;

	private String version;

	private LocalDate dateEffet;

	@Enumerated(EnumType.STRING)
	private Origine origine;

	private OffsetDateTime enregistreLe;

	protected TauxContrat() {
	}

	TauxContrat(String numeroContrat, TypeFrais typeFrais, VersionTarifaire conditions, LocalDate dateEffet,
			Origine origine, OffsetDateTime enregistreLe) {
		this.numeroContrat = numeroContrat;
		this.typeFrais = typeFrais;
		this.tauxPct = conditions.taux(typeFrais);
		this.version = conditions.getVersion();
		this.dateEffet = dateEffet;
		this.origine = origine;
		this.enregistreLe = enregistreLe;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public TypeFrais getTypeFrais() {
		return typeFrais;
	}

	public BigDecimal getTauxPct() {
		return tauxPct;
	}

	public String getVersion() {
		return version;
	}

	public LocalDate getDateEffet() {
		return dateEffet;
	}

	public Origine getOrigine() {
		return origine;
	}

	public OffsetDateTime getEnregistreLe() {
		return enregistreLe;
	}

}
