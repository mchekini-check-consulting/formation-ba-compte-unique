package com.example.compteunique.arbitrage;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.catalogue.CatalogueService.Produit;

// AV-08 (CU-339) / PER-12 (CU-319) : arbitrage demandé par la cliente (db/migration/V67__arbitrage.sql). Statut, motif et
// montant réel sont lus dans l'ordre, jamais recopiés.
@Entity
@Table(schema = "arbitrage", name = "demande_arbitrage")
public class DemandeArbitrage {

	@Id
	private UUID ordreId;

	private String numeroContrat;

	@Enumerated(EnumType.STRING)
	private Produit produit;

	private String supportDepart;

	private String supportArrivee;

	private BigDecimal montantDemande;

	private boolean totalite;

	private BigDecimal montantEstime;

	private OffsetDateTime demandeLe;

	protected DemandeArbitrage() {
	}

	DemandeArbitrage(UUID ordreId, String numeroContrat, Produit produit, String supportDepart, String supportArrivee,
			BigDecimal montantDemande, boolean totalite, BigDecimal montantEstime, OffsetDateTime demandeLe) {
		this.ordreId = ordreId;
		this.numeroContrat = numeroContrat;
		this.produit = produit;
		this.supportDepart = supportDepart;
		this.supportArrivee = supportArrivee;
		this.montantDemande = montantDemande;
		this.totalite = totalite;
		this.montantEstime = montantEstime;
		this.demandeLe = demandeLe;
	}

	/** Même demande (double envoi) : même contrat, mêmes supports, même montant ou même « Tout arbitrer ». */
	boolean memeDemande(String contrat, String depart, String arrivee, BigDecimal montant, boolean tout) {
		return numeroContrat.equals(contrat) && supportDepart.equals(depart) && supportArrivee.equals(arrivee)
				&& totalite == tout && (tout || montant != null && montantDemande.compareTo(montant) == 0);
	}

	public UUID getOrdreId() {
		return ordreId;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public Produit getProduit() {
		return produit;
	}

	public String getSupportDepart() {
		return supportDepart;
	}

	public String getSupportArrivee() {
		return supportArrivee;
	}

	/** Montant saisi ; vide pour « Tout arbitrer ». */
	public BigDecimal getMontantDemande() {
		return montantDemande;
	}

	public boolean isTotalite() {
		return totalite;
	}

	public BigDecimal getMontantEstime() {
		return montantEstime;
	}

	public OffsetDateTime getDemandeLe() {
		return demandeLe;
	}

	@Override
	public boolean equals(Object autre) {
		return autre instanceof DemandeArbitrage d && Objects.equals(ordreId, d.ordreId);
	}

	@Override
	public int hashCode() {
		return Objects.hashCode(ordreId);
	}

}
