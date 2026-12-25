package com.example.compteunique.patrimoine;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * CU-356 : un produit de Mon patrimoine. id : ce qui ouvre sa page (compte, contrat) ; reference : référence courte
 * affichée. montant : valeur de la page du produit (crédit : montant emprunté en attente des fonds, capital restant dû
 * ensuite). dateValeur : date de la dernière valeur liquidative (PER, assurance vie). enCoursInvestissement :
 * versements débités pas encore exécutés (PER, assurance vie). statut, finRetractation (pendant le délai seulement),
 * mensualite, prochaineEcheance : crédit. ouvertLe : ouverture du contrat (PER, assurance vie ; CU-706).
 */
public record Produit(TypeProduit type, String id, String reference, BigDecimal montant, LocalDate dateValeur,
		BigDecimal enCoursInvestissement, String statut, LocalDate finRetractation, BigDecimal mensualite,
		LocalDate prochaineEcheance, LocalDate ouvertLe) {

	static Produit simple(TypeProduit type, String id, String reference, BigDecimal montant) {
		return new Produit(type, id, reference, montant, null, null, null, null, null, null, null);
	}

}
