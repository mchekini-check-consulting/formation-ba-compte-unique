package com.example.compteunique.documents;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-34 : copie d'un document signé, figée à la signature (table créée par db/migration/V49__documents_signes.sql).
// Jamais modifiée : aucune méthode ne change ses champs après sa création.
@Entity
@Table(name = "document_signe")
public class DocumentSigne {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 36, unique = true, updatable = false)
	private String reference;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 40, updatable = false)
	private TypeDocument type;

	@Column(nullable = false, length = 120, updatable = false)
	private String titre;

	@Column(nullable = false, length = 20, updatable = false)
	private String version;

	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private String contenu;

	@Column(nullable = false, length = 64, updatable = false)
	private String empreinte;

	@Column(name = "signe_le", nullable = false, updatable = false)
	private OffsetDateTime signeLe;

	@Column(name = "livret_a_id", updatable = false)
	private Long livretAId;

	protected DocumentSigne() {
	}

	DocumentSigne(UUID customerId, NouveauDocument document, String empreinte) {
		this.reference = UUID.randomUUID().toString();
		this.customerId = customerId;
		this.type = document.type();
		this.titre = document.titre();
		this.version = document.version();
		this.contenu = document.contenu();
		this.empreinte = empreinte;
		this.signeLe = document.signeLe();
		this.livretAId = document.livretAId();
	}

	public Long getId() {
		return id;
	}

	public String getReference() {
		return reference;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public TypeDocument getType() {
		return type;
	}

	public String getTitre() {
		return titre;
	}

	public String getVersion() {
		return version;
	}

	public String getContenu() {
		return contenu;
	}

	public String getEmpreinte() {
		return empreinte;
	}

	public OffsetDateTime getSigneLe() {
		return signeLe;
	}

	public Long getLivretAId() {
		return livretAId;
	}

}
