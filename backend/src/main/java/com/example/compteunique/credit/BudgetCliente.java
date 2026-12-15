package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * CU-355 critère 5 : revenus, charges et crédits en cours de la cliente, repris de son dossier. Ils seront déclarés
 * avec CU-363 ; d'ici là, {@link BudgetNonDeclare} répond « inconnu » et le taux d'endettement reste à calculer.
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
