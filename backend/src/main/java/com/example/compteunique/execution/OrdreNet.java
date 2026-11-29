package com.example.compteunique.execution;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-377 : ordre net d'un support, transmis à la société de gestion (achats et ventes du jour compensés).
@Entity
@Table(schema = "execution", name = "ordre_net")
class OrdreNet {

	/** Réponse de la société de gestion ; NON_TRANSMIS : net nul. */
	enum ReponseNet {
		ACCEPTE, REJETE, NON_TRANSMIS
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private Long executionId;

	private String codeSupport;

	@Enumerated(EnumType.STRING)
	private Sens sens;

	private BigDecimal montant;

	private OffsetDateTime transmisLe;

	@Enumerated(EnumType.STRING)
	private ReponseNet reponse;

	private String motif;

	protected OrdreNet() {
	}

	OrdreNet(Long executionId, String codeSupport, Sens sens, BigDecimal montant, OffsetDateTime transmisLe,
			ReponseNet reponse, String motif) {
		this.executionId = executionId;
		this.codeSupport = codeSupport;
		this.sens = sens;
		this.montant = montant;
		this.transmisLe = transmisLe;
		this.reponse = reponse;
		this.motif = motif;
	}

	Long getId() {
		return id;
	}

	String getCodeSupport() {
		return codeSupport;
	}

	Sens getSens() {
		return sens;
	}

	BigDecimal getMontant() {
		return montant;
	}

	OffsetDateTime getTransmisLe() {
		return transmisLe;
	}

	ReponseNet getReponse() {
		return reponse;
	}

	String getMotif() {
		return motif;
	}

}
