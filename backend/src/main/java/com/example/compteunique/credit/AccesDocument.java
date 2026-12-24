package com.example.compteunique.credit;

import java.time.OffsetDateTime;

import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * CU-604 : trace d'un accès à un justificatif (V79), gardée après l'effacement du dossier. Ni cliente, ni nom de fichier.
 * resultat : REUSSI ou le code du refus ({@link DocumentRefuse.Refus}).
 */
@Entity
@Table(schema = "credit", name = "acces_document")
public class AccesDocument {

	/** SUPPRESSION : demandée par la cliente ; EFFACEMENT : dossier effacé après 6 mois (écrit par requête). */
	public enum Acces {
		CONSULTATION, DEPOT, REMPLACEMENT, TELECHARGEMENT, SUPPRESSION, EFFACEMENT
	}

	static final String REUSSI = "REUSSI";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "survenu_le", nullable = false, updatable = false)
	private OffsetDateTime survenuLe;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 20)
	private Acces acces;

	@Column(nullable = false, updatable = false, length = 30)
	private String resultat;

	@Column(name = "dossier_id", nullable = false, updatable = false)
	private Long dossierId;

	@Enumerated(EnumType.STRING)
	@Column(name = "type_document", updatable = false, length = 30)
	private TypeDocument typeDocument;

	protected AccesDocument() {
	}

	AccesDocument(OffsetDateTime survenuLe, Acces acces, String resultat, Long dossierId, TypeDocument typeDocument) {
		this.survenuLe = survenuLe;
		this.acces = acces;
		this.resultat = resultat;
		this.dossierId = dossierId;
		this.typeDocument = typeDocument;
	}

	public Acces getAcces() {
		return acces;
	}

	public String getResultat() {
		return resultat;
	}

}
