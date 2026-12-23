package com.example.compteunique.clausedeces;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-343 / CU-620 : preuve de signature, une ligne par code envoyé et par saisie, jamais le code. Jamais modifiée. */
@Entity
@Table(schema = "clause_deces", name = "signature")
public class SignatureClause {

	/** Ce qui s'est passé. */
	public enum Resultat {
		CODE_ENVOYE, CORRECT, INCORRECT, EXPIRE, BLOQUE, ABANDONNE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID demandeId;

	@Enumerated(EnumType.STRING)
	private Resultat resultat;

	private OffsetDateTime le;

	protected SignatureClause() {
	}

	SignatureClause(UUID demandeId, Resultat resultat, OffsetDateTime le) {
		this.demandeId = demandeId;
		this.resultat = resultat;
		this.le = le;
	}

	public UUID getDemandeId() {
		return demandeId;
	}

	public Resultat getResultat() {
		return resultat;
	}

	public OffsetDateTime getLe() {
		return le;
	}

}
