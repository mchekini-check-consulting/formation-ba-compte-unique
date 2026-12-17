package com.example.compteunique.simulateurav;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface ParametreSimulateurAvRepository extends JpaRepository<ParametreSimulateurAv, Long> {

	/** Versions, de la plus récente à la plus ancienne. */
	List<ParametreSimulateurAv> findAllByOrderByDebutValiditeDesc();

	boolean existsByDebutValidite(LocalDate debutValidite);

}
