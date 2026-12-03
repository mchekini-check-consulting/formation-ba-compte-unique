package com.example.compteunique.versement;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Décision PO V1 du 02/12/2026 : preuve de signature d'un versement libre. Une ligne par code envoyé et par saisie, avec
 * son résultat, jamais le code. Jamais modifiée.
 */
@Entity
@Table(schema = "versement", name = "signature_versement")
public class SignatureVersement {

	/** Ce qui s'est passé. */
	public enum Resultat {
		CODE_ENVOYE, CORRECT, INCORRECT, EXPIRE, BLOQUE, ABANDONNE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID versementId;

	private String resultat;

	private OffsetDateTime le;

	protected SignatureVersement() {
	}

	SignatureVersement(UUID versementId, Resultat resultat, OffsetDateTime le) {
		this.versementId = versementId;
		this.resultat = resultat.name();
		this.le = le;
	}

	public UUID getVersementId() {
		return versementId;
	}

	public String getResultat() {
		return resultat;
	}

	public OffsetDateTime getLe() {
		return le;
	}

}
