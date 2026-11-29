package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

interface HistoriqueVlRepository extends JpaRepository<HistoriqueVl, Long> {

	boolean existsBySupportAndDateVl(Support support, LocalDate dateVl);

	Optional<HistoriqueVl> findBySupportCodeIsinAndDateVl(String codeIsin, LocalDate dateVl);

	/** CU-377 : première valeur datée de ces jours (bornes comprises), la plus ancienne d'abord. */
	Optional<HistoriqueVl> findFirstBySupportCodeIsinAndDateVlBetweenOrderByDateVl(String codeIsin, LocalDate debut,
			LocalDate fin);

	Optional<HistoriqueVl> findFirstBySupportCodeIsinAndDateVlLessThanEqualOrderByDateVlDesc(String codeIsin,
			LocalDate jusquA);

	List<HistoriqueVl> findBySupportCodeIsinOrderByDateVlDesc(String codeIsin);

}
