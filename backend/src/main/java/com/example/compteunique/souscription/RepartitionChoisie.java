package com.example.compteunique.souscription;

import java.math.BigDecimal;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-528 : ligne de la répartition choisie avant la signature en gestion libre, telle que saisie (en % ou en euros).
@Entity
@Table(schema = "souscription", name = "repartition_choisie")
public class RepartitionChoisie {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private Long souscriptionId;

	private int rang;

	private String codeSupport;

	private BigDecimal valeur;

	protected RepartitionChoisie() {
	}

	RepartitionChoisie(Long souscriptionId, int rang, String codeSupport, BigDecimal valeur) {
		this.souscriptionId = souscriptionId;
		this.rang = rang;
		this.codeSupport = codeSupport;
		this.valeur = valeur;
	}

	public Long getSouscriptionId() {
		return souscriptionId;
	}

	public String getCodeSupport() {
		return codeSupport;
	}

	public BigDecimal getValeur() {
		return valeur;
	}

}
