package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * CU-355 critère 5 : revenus, charges et crédits en cours de la cliente, déclarés avec CU-363
 * ({@link SituationFinanciereCliente}). Vide si rien n'a été déclaré ou si la déclaration date de plus de 12 mois :
 * le taux d'endettement reste alors à calculer.
 */
public interface BudgetCliente {

	/** Montants mensuels : revenus nets, loyer ou mensualité immobilière, mensualités des crédits en cours. */
	record Budget(BigDecimal revenusNets, BigDecimal loyerOuCreditImmobilier, BigDecimal creditsEnCours) {

		BigDecimal charges() {
			return loyerOuCreditImmobilier.add(creditsEnCours);
		}

	}

	Optional<Budget> budget(UUID customerId);

}
