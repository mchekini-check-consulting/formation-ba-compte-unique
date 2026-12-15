package com.example.compteunique.credit;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DemandeCreditRepository extends JpaRepository<DemandeCredit, Long> {

	/** CU-366 : la demande déjà faite depuis cette simulation de la cliente (une seule par simulation). */
	Optional<DemandeCredit> findBySimulationIdAndCustomerId(long simulationId, UUID customerId);

}
