package com.example.compteunique.execution;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface OrdreNonExecuteRepository extends JpaRepository<OrdreNonExecute, Long> {

	List<OrdreNonExecute> findByExecutionIdOrderById(Long executionId);

}
