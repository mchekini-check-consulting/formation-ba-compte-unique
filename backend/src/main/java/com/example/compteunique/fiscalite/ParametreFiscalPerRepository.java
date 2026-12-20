package com.example.compteunique.fiscalite;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface ParametreFiscalPerRepository extends JpaRepository<ParametreFiscalPer, Long> {

	/** Versions, de la plus récente à la plus ancienne. */
	List<ParametreFiscalPer> findAllByOrderByDebutValiditeDesc();

	boolean existsByDebutValidite(LocalDate debutValidite);

}
