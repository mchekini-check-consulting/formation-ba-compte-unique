package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-602 : une épargne détenue dans une autre banque, déclarée par la cliente (V78). */
@Entity
@Table(schema = "credit", name = "epargne_declaree")
public class EpargneDeclaree {

	public enum TypeEpargne {
		LIVRET, EPARGNE_LOGEMENT, ASSURANCE_VIE, PER, EPARGNE_SALARIALE, TITRES, AUTRE
	}

	@Embeddable
	public record Contenu(@Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) TypeEpargne type,
			@Column(nullable = false, precision = 12, scale = 2) BigDecimal montant) {
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Embedded
	private Contenu contenu;

	protected EpargneDeclaree() {
	}

	EpargneDeclaree(UUID customerId, Contenu contenu) {
		this.customerId = customerId;
		this.contenu = contenu;
	}

	void modifier(Contenu nouveau) {
		this.contenu = nouveau;
	}

	public Long getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Contenu getContenu() {
		return contenu;
	}

}
