package com.example.compteunique.gestion;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ChangementGestionRepository extends JpaRepository<ChangementGestion, Long> {

	List<ChangementGestion> findByNumeroContratOrderByIdDesc(String numeroContrat);

	/** Contrats passés au moins une fois sous mandat (frais du mandat). */
	@Query("select distinct c.numeroContrat from ChangementGestion c where c.mode = :mode order by c.numeroContrat")
	List<String> contratsPassesEn(@Param("mode") ModeGestion mode);

}
