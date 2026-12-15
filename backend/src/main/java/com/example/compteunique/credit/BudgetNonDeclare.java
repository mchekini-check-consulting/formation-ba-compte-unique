package com.example.compteunique.credit;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

// CU-355, option A (BA, 14/12/2026) : tant que CU-363 (déclarer ses revenus et charges) n'existe pas, aucun budget
// n'est connu. CU-363 remplacera cette classe par une implémentation qui lit le dossier de la cliente.
@Component
class BudgetNonDeclare implements BudgetCliente {

	@Override
	public Optional<Budget> budget(UUID customerId) {
		return Optional.empty();
	}

}
