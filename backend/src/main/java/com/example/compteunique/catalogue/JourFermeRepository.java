package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

interface JourFermeRepository extends JpaRepository<JourFerme, Long> {

	boolean existsByJour(LocalDate jour);

	boolean existsByJourBetween(LocalDate debut, LocalDate fin);

	List<JourFerme> findAllByOrderByJour();

	@Transactional
	long deleteByJour(LocalDate jour);

}
