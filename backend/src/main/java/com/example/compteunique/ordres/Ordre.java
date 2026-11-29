package com.example.compteunique.ordres;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.ordres.OrdresService.DemandeOrdre;

// CU-376 (TECH-08) : un ordre, identifié par l'identifiant créé par l'écran (db/migration/V31__ordres.sql), en euros
// (montant) ou en nombre de parts du support vendu, et sa date d'annulation (V33__ordres_parts_et_annulation.sql).
// CU-377 (TECH-09) : son exécution réelle (V40__execution_des_ordres.sql), qui remplace l'estimation.
@Entity
@Table(schema = "ordres", name = "ordre")
public class Ordre {

	@Id
	private UUID id;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private TypeOrdre type;

	private String supportDepart;

	private String supportArrivee;

	private BigDecimal montant;

	private BigDecimal nombreParts;

	private OffsetDateTime demandeLe;

	private LocalDate dateExecutionPrevue;

	@Enumerated(EnumType.STRING)
	private StatutOrdre statut;

	private String motifRejet;

	private UUID evenementId;

	private OffsetDateTime annuleLe;

	private BigDecimal montantReel;

	private BigDecimal partsReelles;

	private BigDecimal montantVente;

	private LocalDate dateVlVente;

	private OffsetDateTime executeLe;

	protected Ordre() {
	}

	Ordre(DemandeOrdre demande, OffsetDateTime demandeLe, LocalDate dateExecutionPrevue) {
		this.id = demande.id();
		this.numeroContrat = demande.numeroContrat().trim();
		this.type = demande.type();
		this.supportDepart = demande.supportDepart();
		this.supportArrivee = demande.supportArrivee();
		this.montant = demande.montant() == null ? null : demande.montant().setScale(2, RoundingMode.UNNECESSARY);
		this.nombreParts = demande.nombreParts() == null ? null
				: demande.nombreParts().setScale(6, RoundingMode.UNNECESSARY);
		this.demandeLe = demandeLe;
		this.dateExecutionPrevue = dateExecutionPrevue;
		this.statut = StatutOrdre.DEMANDE;
	}

	void evenementEnregistre(UUID evenement) {
		this.evenementId = evenement;
	}

	void annuler(OffsetDateTime le) {
		this.statut = StatutOrdre.ANNULE;
		this.annuleLe = le;
	}

	/** CU-377 : pas encore de valeur liquidative (ou achat d'un arbitrage à la VL suivante). */
	void mettreEnCours() {
		this.statut = StatutOrdre.EN_COURS;
	}

	/** CU-377 : vente d'un arbitrage exécutée ; l'achat suivra, avec le montant réellement obtenu. */
	void vendu(BigDecimal montant, LocalDate dateVl) {
		this.statut = StatutOrdre.EN_COURS;
		this.montantVente = montant;
		this.dateVlVente = dateVl;
	}

	/** CU-377 : ordre exécuté ; montant et parts réels (parts vides pour le fonds en euros). */
	void executer(BigDecimal montant, BigDecimal parts, OffsetDateTime le) {
		this.statut = StatutOrdre.EXECUTE;
		this.montantReel = montant;
		this.partsReelles = parts;
		this.executeLe = le;
	}

	void rejeter(String motif) {
		this.statut = StatutOrdre.REJETE;
		this.motifRejet = motif;
	}

	/** Vrai pour un ordre exprimé en nombre de parts (le montant est alors vide). */
	public boolean enParts() {
		return nombreParts != null;
	}

	public UUID getId() {
		return id;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public TypeOrdre getType() {
		return type;
	}

	public String getSupportDepart() {
		return supportDepart;
	}

	public String getSupportArrivee() {
		return supportArrivee;
	}

	/** Montant en euros ; vide pour un ordre en parts. */
	public BigDecimal getMontant() {
		return montant;
	}

	/** Nombre de parts vendues ; vide pour un ordre en euros. */
	public BigDecimal getNombreParts() {
		return nombreParts;
	}

	public OffsetDateTime getDemandeLe() {
		return demandeLe;
	}

	public LocalDate getDateExecutionPrevue() {
		return dateExecutionPrevue;
	}

	public StatutOrdre getStatut() {
		return statut;
	}

	public String getMotifRejet() {
		return motifRejet;
	}

	public UUID getEvenementId() {
		return evenementId;
	}

	public OffsetDateTime getAnnuleLe() {
		return annuleLe;
	}

	/** Montant réel d'un ordre exécuté ; vide avant. */
	public BigDecimal getMontantReel() {
		return montantReel;
	}

	/** Nombre de parts réellement achetées ou vendues ; vide avant l'exécution et pour le fonds en euros. */
	public BigDecimal getPartsReelles() {
		return partsReelles;
	}

	/** Arbitrage : montant réellement obtenu à la vente ; vide tant qu'elle n'est pas exécutée. */
	public BigDecimal getMontantVente() {
		return montantVente;
	}

	/** Arbitrage : date de la VL de la vente ; l'achat se fait à la VL suivante. */
	public LocalDate getDateVlVente() {
		return dateVlVente;
	}

	public OffsetDateTime getExecuteLe() {
		return executeLe;
	}

}
