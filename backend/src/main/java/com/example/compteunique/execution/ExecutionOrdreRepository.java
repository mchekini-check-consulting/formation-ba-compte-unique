package com.example.compteunique.execution;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ExecutionOrdreRepository extends JpaRepository<ExecutionOrdre, UUID> {

	List<ExecutionOrdre> findByExecutionIdOrderByNumeroContratAscCodeSupportAsc(Long executionId);

	List<ExecutionOrdre> findByEvenementIdIn(Collection<UUID> evenementIds);

	List<ExecutionOrdre> findByOrdreIdIn(Collection<UUID> ordreIds);

}
