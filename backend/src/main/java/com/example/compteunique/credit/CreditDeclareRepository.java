package com.example.compteunique.credit;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface CreditDeclareRepository extends JpaRepository<CreditDeclare, Long> {

	List<CreditDeclare> findByCustomerIdOrderById(UUID customerId);

}
