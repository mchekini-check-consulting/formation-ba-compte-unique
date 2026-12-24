package com.example.compteunique.credit;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface EpargneDeclareeRepository extends JpaRepository<EpargneDeclaree, Long> {

	List<EpargneDeclaree> findByCustomerIdOrderById(UUID customerId);

}
