package com.example.compteunique.execution;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.ordres.SuiviOrdres.OrdreAExecuter;

// CU-377 (décision PO du 29/11/2026, D7) : achat rejeté après la vente d'un arbitrage ; le montant de la vente attend une
// décision, sans rachat automatique du support de départ.
@Entity
@Table(schema = "execution", name = "arbitrage_en_attente")
class ArbitrageEnAttente {

	static final String EN_ATTENTE = "EN_ATTENTE_DE_DECISION";

	@Id
	private UUID ordreId;

	private String numeroContrat;

	private String supportDepart;

	private String supportArrivee;

	private BigDecimal montant;

	private String motif;

	private String statut;

	private OffsetDateTime depuis;

	protected ArbitrageEnAttente() {
	}

	ArbitrageEnAttente(OrdreAExecuter ordre, String motif, OffsetDateTime depuis) {
		this.ordreId = ordre.id();
		this.numeroContrat = ordre.numeroContrat();
		this.supportDepart = ordre.supportDepart();
		this.supportArrivee = ordre.supportArrivee();
		this.montant = ordre.montantVente();
		this.motif = motif;
		this.statut = EN_ATTENTE;
		this.depuis = depuis;
	}

	UUID getOrdreId() {
		return ordreId;
	}

	String getNumeroContrat() {
		return numeroContrat;
	}

	String getSupportDepart() {
		return supportDepart;
	}

	String getSupportArrivee() {
		return supportArrivee;
	}

	BigDecimal getMontant() {
		return montant;
	}

	String getMotif() {
		return motif;
	}

	String getStatut() {
		return statut;
	}

	OffsetDateTime getDepuis() {
		return depuis;
	}

}
