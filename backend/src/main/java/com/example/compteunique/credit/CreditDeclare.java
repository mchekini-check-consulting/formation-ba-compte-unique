package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-602 : un crédit en cours déclaré par la cliente (V78). Sans lien avec un dossier : CU-627 pourra le réutiliser. */
@Entity
@Table(schema = "credit", name = "credit_declare")
public class CreditDeclare {

	public enum TypeCredit {
		AUTO, IMMOBILIER, TRAVAUX, PERSONNEL, RENOUVELABLE, ETUDIANT, AUTRE
	}

	/** mensualite : assurance comprise ; banque : facultative. */
	@Embeddable
	public record Contenu(@Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) TypeCredit type,
			@Column(nullable = false, precision = 12, scale = 2) BigDecimal mensualite,
			@Column(name = "capital_restant", nullable = false, precision = 12, scale = 2) BigDecimal capitalRestant,
			@Column(name = "date_fin", nullable = false) LocalDate dateFin, @Column(length = 100) String banque) {
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Embedded
	private Contenu contenu;

	protected CreditDeclare() {
	}

	CreditDeclare(UUID customerId, Contenu contenu) {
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
