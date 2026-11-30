package com.example.compteunique.execution;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface OrdreNetRepository extends JpaRepository<OrdreNet, Long> {

	List<OrdreNet> findByExecutionIdOrderByCodeSupport(Long executionId);

}
