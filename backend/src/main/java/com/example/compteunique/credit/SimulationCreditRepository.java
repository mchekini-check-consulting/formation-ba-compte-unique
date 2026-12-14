package com.example.compteunique.credit;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SimulationCreditRepository extends JpaRepository<SimulationCredit, Long> {

	/** CU-357 : dernière simulation de la cliente (celle dont la fiche d'information doit être lue). */
	Optional<SimulationCredit> findFirstByCustomerIdOrderByIdDesc(UUID customerId);

}
