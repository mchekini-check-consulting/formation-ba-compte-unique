package com.example.compteunique.registre;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface InstantanePositionRepository extends JpaRepository<InstantanePosition, Long> {

	List<InstantanePosition> findByDateMetierAndNumeroContratOrderByCodeSupport(LocalDate dateMetier,
			String numeroContrat);

	/** Purge de test seulement. */
	void deleteByNumeroContratIn(Collection<String> contrats);

}
