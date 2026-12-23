package com.example.compteunique.dossier;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * CU-573 : reprise d'un dossier existant, en attente de la pièce et du selfie (table créée par
 * db/migration/V71__reprise_dossier.sql). Le dossier n'est pas modifié tant qu'ils ne sont pas validés.
 */
@Entity
@Table(name = "reprise_dossier")
public class RepriseDossier {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 64, updatable = false)
	private String reference;

	@Column(name = "dossier_id", nullable = false, updatable = false)
	private Long dossierId;

	/** Saisie déjà contrôlée et nettoyée par DossierService. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, updatable = false)
	private IdentiteRequete identite;

	@Column(name = "creee_le", nullable = false, updatable = false)
	private OffsetDateTime creeeLe;

	@Column(name = "controles_ok", nullable = false)
	private boolean controlesOk;

	@Column(name = "piece_ok", nullable = false)
	private boolean pieceOk;

	protected RepriseDossier() {
	}

	RepriseDossier(Long dossierId, IdentiteRequete identite, OffsetDateTime creeeLe) {
		this.reference = UUID.randomUUID().toString();
		this.dossierId = dossierId;
		this.identite = identite;
		this.creeeLe = creeeLe;
	}

	void controlesFavorables() {
		controlesOk = true;
	}

	void pieceValidee() {
		pieceOk = true;
	}

	public String getReference() {
		return reference;
	}

	public OffsetDateTime getCreeeLe() {
		return creeeLe;
	}

	Long getDossierId() {
		return dossierId;
	}

	IdentiteRequete getIdentite() {
		return identite;
	}

	boolean isControlesOk() {
		return controlesOk;
	}

	boolean isPieceOk() {
		return pieceOk;
	}

}
