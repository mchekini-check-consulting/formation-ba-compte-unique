package com.example.compteunique.conformite;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.catalogue.CatalogueService.Produit;

// CU-10 : un contrôle gel des avoirs / PPE, avec son résultat, sa date et la demande concernée ; pour une cliente PPE,
// la demande de traitement et la décision du responsable.
@Entity
@Table(schema = "conformite", name = "controle")
public class Controle {

	/** Demande concernée par le contrôle. */
	public enum Operation {
		SOUSCRIPTION, PROPOSITION,
		/** AV-11 (CU-340) : gel des avoirs seulement, avant le code de signature et avant chaque virement. */
		RACHAT
	}

	/** Résultat du contrôle, puis décision du responsable. */
	public enum Statut {
		/** Aucune correspondance. */
		VALIDE,
		/** PPE : un responsable doit décider. */
		ATTENTE_RESPONSABLE,
		/** PPE : accord du responsable. */
		ACCORDE,
		/** PPE : refus du responsable. */
		REFUSE,
		/** Gel des avoirs : bloqué, conformité alertée. */
		BLOQUE,
		/** Service sans réponse après les relances : en attente, conseiller alerté. */
		EN_ATTENTE,
		/** Contrôle clos avant V43 ; depuis, le résultat et la décision sont gardés (closLe). */
		CLOS
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID customerId;

	@Enumerated(EnumType.STRING)
	private Operation operation;

	@Enumerated(EnumType.STRING)
	private Produit produit;

	private Long souscriptionId;

	@Enumerated(EnumType.STRING)
	private Statut statut;

	private int essais;

	private OffsetDateTime controleLe;

	private OffsetDateTime alerteConformiteLe;

	private OffsetDateTime conseillerAlerteLe;

	private String responsable;

	private String motif;

	private OffsetDateTime decideLe;

	private OffsetDateTime informeeLe;

	private OffsetDateTime utiliseLe;

	/** Demande remplacée par une nouvelle saisie, ou close depuis la page de test. */
	private OffsetDateTime closLe;

	protected Controle() {
	}

	Controle(UUID customerId, Operation operation, Produit produit, Long souscriptionId, Statut statut, int essais,
			OffsetDateTime controleLe) {
		this.customerId = customerId;
		this.operation = operation;
		this.produit = produit;
		this.souscriptionId = souscriptionId;
		this.statut = statut;
		this.essais = essais;
		this.controleLe = controleLe;
		if (statut == Statut.BLOQUE) {
			alerteConformiteLe = controleLe;
		}
		if (statut == Statut.EN_ATTENTE) {
			conseillerAlerteLe = controleLe;
		}
	}

	void decider(boolean accord, String responsable, String motif, OffsetDateTime le) {
		this.statut = accord ? Statut.ACCORDE : Statut.REFUSE;
		this.responsable = responsable;
		this.motif = motif;
		this.decideLe = le;
	}

	void informee(OffsetDateTime le) {
		informeeLe = le;
	}

	void clore(OffsetDateTime le) {
		closLe = le;
	}

	boolean estClos() {
		return closLe != null || statut == Statut.CLOS;
	}

	void utiliser(OffsetDateTime le) {
		utiliseLe = le;
	}

	public Long getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Operation getOperation() {
		return operation;
	}

	public Produit getProduit() {
		return produit;
	}

	public Long getSouscriptionId() {
		return souscriptionId;
	}

	public Statut getStatut() {
		return statut;
	}

	public int getEssais() {
		return essais;
	}

	public OffsetDateTime getControleLe() {
		return controleLe;
	}

	public OffsetDateTime getAlerteConformiteLe() {
		return alerteConformiteLe;
	}

	public OffsetDateTime getConseillerAlerteLe() {
		return conseillerAlerteLe;
	}

	public String getResponsable() {
		return responsable;
	}

	public String getMotif() {
		return motif;
	}

	public OffsetDateTime getDecideLe() {
		return decideLe;
	}

	public OffsetDateTime getInformeeLe() {
		return informeeLe;
	}

	public OffsetDateTime getUtiliseLe() {
		return utiliseLe;
	}

}
