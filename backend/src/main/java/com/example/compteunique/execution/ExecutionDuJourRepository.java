package com.example.compteunique.execution;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ExecutionDuJourRepository extends JpaRepository<ExecutionDuJour, Long> {

	/** 1 si l'exécution de ce jour vient d'être ouverte, 0 si elle existait déjà (même avec 2 réplicas). */
	@Modifying
	@Query(value = "insert into execution.execution_du_jour (date_metier, evenement_id, debut) "
			+ "values (:jour, :evenementId, :debut) on conflict (date_metier) do nothing", nativeQuery = true)
	int ouvrir(@Param("jour") LocalDate jour, @Param("evenementId") UUID evenementId,
			@Param("debut") OffsetDateTime debut);

	Optional<ExecutionDuJour> findByDateMetier(LocalDate dateMetier);

	List<ExecutionDuJour> findTop10ByOrderByIdDesc();

}
