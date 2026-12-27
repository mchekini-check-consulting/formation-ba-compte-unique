package com.example.compteunique.virement;

import java.time.OffsetDateTime;

import org.springframework.data.domain.Persistable;

import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FichierDocument.Format;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-707 : justificatif d'une demande (V86), nom et contenu chiffrés comme ceux du prêt immobilier. Jamais modifié. */
@Entity
@Table(name = "justificatif_virement")
public class JustificatifVirement implements Persistable<Long> {

	@Id
	@Column(name = "demande_id")
	private Long demandeId;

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

	protected JustificatifVirement() {
	}

	JustificatifVirement(Long demandeId, Chiffre c, OffsetDateTime deposeLe) {
		this.demandeId = demandeId;
		this.format = c.format();
		this.taille = c.taille();
		this.versionCle = c.versionCle();
		this.nom = c.nom();
		this.contenu = c.contenu();
		this.deposeLe = deposeLe;
	}

	@Override
	public Long getId() {
		return demandeId;
	}

	/** Seule écriture possible : la création (sinon JPA relirait la ligne avant de l'ajouter). */
	@Override
	public boolean isNew() {
		return true;
	}

	Format getFormat() {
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
