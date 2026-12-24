package com.example.compteunique.credit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SimulationImmobiliereRepository extends JpaRepository<SimulationImmobiliere, Long> {

	/** CU-600 : la dernière simulation, reprise au départ d'un dossier. */
	Optional<SimulationImmobiliere> findFirstByCustomerIdOrderByIdDesc(UUID customerId);

	List<SimulationImmobiliere> findByCustomerIdOrderById(UUID customerId);

}
