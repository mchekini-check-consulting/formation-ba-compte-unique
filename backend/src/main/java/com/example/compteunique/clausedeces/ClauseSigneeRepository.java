package com.example.compteunique.clausedeces;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ClauseSigneeRepository extends JpaRepository<ClauseSignee, Long> {

	/** De la clause en vigueur à la plus ancienne. */
	List<ClauseSignee> findByNumeroContratOrderByVersionDesc(String numeroContrat);

	/** Verrou du contrat jusqu'à la fin de la transaction : deux signatures ne créent jamais la même version. */
	@Query(value = "select 1 from pg_advisory_xact_lock(343, hashtext(:contrat))", nativeQuery = true)
	Integer verrouiller(@Param("contrat") String numeroContrat);

}
