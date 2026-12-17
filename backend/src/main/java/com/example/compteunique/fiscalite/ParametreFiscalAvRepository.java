package com.example.compteunique.fiscalite;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface ParametreFiscalAvRepository extends JpaRepository<ParametreFiscalAv, Long> {

	/** Versions, de la plus récente à la plus ancienne. */
	List<ParametreFiscalAv> findAllByOrderByDebutValiditeDesc();

	boolean existsByDebutValidite(LocalDate debutValidite);

}
