package com.example.compteunique.simulateurper;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface ParametreSimulateurPerRepository extends JpaRepository<ParametreSimulateurPer, Long> {

	/** Versions, de la plus récente à la plus ancienne. */
	List<ParametreSimulateurPer> findAllByOrderByDebutValiditeDesc();

	boolean existsByDebutValidite(LocalDate debutValidite);

}
