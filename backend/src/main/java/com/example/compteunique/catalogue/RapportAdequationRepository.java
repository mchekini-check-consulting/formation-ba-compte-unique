package com.example.compteunique.catalogue;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface RapportAdequationRepository extends JpaRepository<RapportAdequation, Long> {

	List<RapportAdequation> findTop50ByCustomerIdOrderByIdDesc(UUID customerId);

}
