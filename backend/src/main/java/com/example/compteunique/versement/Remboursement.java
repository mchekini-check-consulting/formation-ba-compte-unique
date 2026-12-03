package com.example.compteunique.versement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Décision PO V9 du 02/12/2026 : remboursement d'un versement rejeté à l'exécution. Une ligne par ordre (clé
 * primaire) : un versement n'est remboursé qu'une fois, même si la chaîne est relancée. « Échec » : alerte à l'équipe.
 */
@Entity
@Table(schema = "versement", name = "remboursement")
public class Remboursement {

	static final String REMBOURSE = "REMBOURSE";
	static final String ECHEC = "ECHEC";
	/** Rejeté avant la mise en ligne (migration V46) : alerte D6, remboursé à la main par l'équipe. */
	static final String REPRIS_D6 = "REPRIS_D6";

	@Id
	private UUID ordreId;

	private String numeroContrat;

	private BigDecimal montant;

	private String motif;

	private String statut;

	private Long compteId;

	private OffsetDateTime le;

	protected Remboursement() {
	}

	Remboursement(UUID ordreId, String numeroContrat, BigDecimal montant, String motif, String statut, Long compteId,
			OffsetDateTime le) {
		this.ordreId = ordreId;
		this.numeroContrat = numeroContrat;
		this.montant = montant;
		this.motif = motif;
		this.statut = statut;
		this.compteId = compteId;
		this.le = le;
	}

	public UUID getOrdreId() {
		return ordreId;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public String getMotif() {
		return motif;
	}

	public String getStatut() {
		return statut;
	}

	public boolean estRembourse() {
		return REMBOURSE.equals(statut);
	}

	public Long getCompteId() {
		return compteId;
	}

	public OffsetDateTime getLe() {
		return le;
	}

}
