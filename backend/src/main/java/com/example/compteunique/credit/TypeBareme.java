package com.example.compteunique.credit;

import java.math.BigDecimal;

/**
 * CU-584 : catégories de barèmes de crédit (credit.bareme). Les limites de chaque catégorie ne sont écrites qu'ici.
 * Les catégories du crédit à la consommation et du prêt relais ne sont lues par aucun écran avant CU-585.
 */
public enum TypeBareme {

	USURE_CONSO_JUSQU_A_3000("Taux d'usure, consommation jusqu'à 3 000 €", false),
	USURE_CONSO_3000_A_6000("Taux d'usure, consommation de plus de 3 000 € à 6 000 €", false),
	USURE_CONSO_PLUS_DE_6000("Taux d'usure, consommation de plus de 6 000 €", false),
	USURE_IMMO_MOINS_DE_10_ANS("Taux d'usure, immobilier de moins de 10 ans", false),
	USURE_IMMO_10_A_20_ANS("Taux d'usure, immobilier de 10 à moins de 20 ans", false),
	USURE_IMMO_20_ANS_ET_PLUS("Taux d'usure, immobilier de 20 ans et plus", false),
	USURE_PRET_RELAIS("Taux d'usure, prêt relais", false),
	TAUX_IMMO_10_A_15_ANS("Taux de la banque, immobilier de 10 à 15 ans", false),
	TAUX_IMMO_15_A_20_ANS("Taux de la banque, immobilier de plus de 15 à 20 ans", false),
	TAUX_IMMO_20_A_25_ANS("Taux de la banque, immobilier de plus de 20 à 25 ans", false),
	ASSURANCE_IMMO("Assurance immobilier, par an, sur le capital emprunté", false),
	FRAIS_DOSSIER_IMMO("Frais de dossier immobilier", true),
	GARANTIE_IMMO("Garantie immobilier, sur le montant du prêt", false);

	private static final BigDecimal TROIS_MILLE = new BigDecimal("3000");
	private static final BigDecimal SIX_MILLE = new BigDecimal("6000");

	private final String libelle;
	private final boolean enEuros;

	TypeBareme(String libelle, boolean enEuros) {
		this.libelle = libelle;
		this.enEuros = enEuros;
	}

	public String getLibelle() {
		return libelle;
	}

	/** Montant en euros ; sinon, taux en %. */
	/** Taux maximum autorisé : une valeur de test à 0 % est refusée, comme pour TauxUsure. */
	boolean isUsure() {
		return name().startsWith("USURE_");
	}

	public boolean isEnEuros() {
		return enEuros;
	}

	static TypeBareme usureConso(BigDecimal montant) {
		if (montant.compareTo(TROIS_MILLE) <= 0) {
			return USURE_CONSO_JUSQU_A_3000;
		}
		return montant.compareTo(SIX_MILLE) <= 0 ? USURE_CONSO_3000_A_6000 : USURE_CONSO_PLUS_DE_6000;
	}

	static TypeBareme usureImmo(int dureeAns) {
		if (dureeAns < 10) {
			return USURE_IMMO_MOINS_DE_10_ANS;
		}
		return dureeAns < 20 ? USURE_IMMO_10_A_20_ANS : USURE_IMMO_20_ANS_ET_PLUS;
	}

	/** Taux de la banque d'un prêt immobilier de 10 à 25 ans. */
	static TypeBareme tauxImmo(int dureeAns) {
		if (dureeAns < 10 || dureeAns > 25) {
			throw new IllegalArgumentException("Aucun taux de la banque pour cette durée");
		}
		if (dureeAns <= 15) {
			return TAUX_IMMO_10_A_15_ANS;
		}
		return dureeAns <= 20 ? TAUX_IMMO_15_A_20_ANS : TAUX_IMMO_20_A_25_ANS;
	}

}
