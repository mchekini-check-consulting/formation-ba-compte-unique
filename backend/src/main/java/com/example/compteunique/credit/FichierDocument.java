package com.example.compteunique.credit;

import java.time.OffsetDateTime;

import org.springframework.http.MediaType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-604 : un fichier d'un document (V79). Nom et contenu chiffrés par {@link ChiffrementDocuments}. */
@Entity
@Table(schema = "credit", name = "fichier_document")
public class FichierDocument {

	/** Constaté sur le contenu ; donne le type envoyé au navigateur. */
	public enum Format {
		PDF(MediaType.APPLICATION_PDF, "pdf"), PNG(MediaType.IMAGE_PNG, "png"), JPEG(MediaType.IMAGE_JPEG, "jpg");

		public final MediaType type;
		final String extension;

		Format(MediaType type, String extension) {
			this.type = type;
			this.extension = extension;
		}
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "document_id", nullable = false, updatable = false)
	private Long documentId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 10)
	private Format format;

	@Column(nullable = false, updatable = false)
	private int taille;

	@Column(name = "version_cle", nullable = false, updatable = false)
	private int versionCle;

	@Column(nullable = false, updatable = false)
	private byte[] nom;

	@Column(nullable = false, updatable = false)
	private byte[] contenu;

	@Column(name = "depose_le", nullable = false, updatable = false)
	private OffsetDateTime deposeLe;

	protected FichierDocument() {
	}

	/** Contenu reçu et contrôlé, puis chiffré ; taille : celle du fichier déposé. */
	public record Chiffre(Format format, int taille, int versionCle, byte[] nom, byte[] contenu) {
	}

	FichierDocument(Long documentId, Chiffre c, OffsetDateTime deposeLe) {
		this.documentId = documentId;
		this.format = c.format();
		this.taille = c.taille();
		this.versionCle = c.versionCle();
		this.nom = c.nom();
		this.contenu = c.contenu();
		this.deposeLe = deposeLe;
	}

	public Format getFormat() {
		return format;
	}

	int getVersionCle() {
		return versionCle;
	}

	byte[] getNom() {
		return nom;
	}

	byte[] getContenu() {
		return contenu;
	}

}
