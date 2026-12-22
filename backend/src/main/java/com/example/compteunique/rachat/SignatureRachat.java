package com.example.compteunique.rachat;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** AV-11 (CU-340) : preuve de signature, une ligne par code envoyé et par saisie, jamais le code. Jamais modifiée. */
@Entity
@Table(schema = "rachat", name = "signature_rachat")
public class SignatureRachat {

	/** Ce qui s'est passé. */
	public enum Resultat {
		CODE_ENVOYE, CORRECT, INCORRECT, EXPIRE, BLOQUE, ABANDONNE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID rachatId;

	@Enumerated(EnumType.STRING)
	private Resultat resultat;

	private OffsetDateTime le;

	protected SignatureRachat() {
	}

	SignatureRachat(UUID rachatId, Resultat resultat, OffsetDateTime le) {
		this.rachatId = rachatId;
		this.resultat = resultat;
		this.le = le;
	}

	public UUID getRachatId() {
		return rachatId;
	}

	public Resultat getResultat() {
		return resultat;
	}

	public OffsetDateTime getLe() {
		return le;
	}

}
