package com.example.compteunique.tarifs;

import java.math.BigDecimal;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-529 : un taux d'une version tarifaire ; vide : non renseigné.
@Entity
@Table(schema = "tarifs", name = "taux_produit")
class TauxProduit {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	private TypeFrais typeFrais;

	private BigDecimal tauxPct;

	protected TauxProduit() {
	}

	TauxProduit(TypeFrais typeFrais, BigDecimal tauxPct) {
		this.typeFrais = typeFrais;
		this.tauxPct = tauxPct;
	}

	TypeFrais getTypeFrais() {
		return typeFrais;
	}

	BigDecimal getTauxPct() {
		return tauxPct;
	}

}
