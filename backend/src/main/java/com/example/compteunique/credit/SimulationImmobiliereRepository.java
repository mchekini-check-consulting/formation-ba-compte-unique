package com.example.compteunique.credit;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SimulationImmobiliereRepository extends JpaRepository<SimulationImmobiliere, Long> {

	List<SimulationImmobiliere> findByCustomerIdOrderById(UUID customerId);

}
