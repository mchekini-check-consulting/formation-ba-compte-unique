package com.example.compteunique.tarifs;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface TauxContratRepository extends JpaRepository<TauxContrat, Long> {

	boolean existsByNumeroContrat(String numeroContrat);

	List<TauxContrat> findByNumeroContratOrderById(String numeroContrat);

	Optional<TauxContrat> findByNumeroContratAndTypeFrais(String numeroContrat, TypeFrais typeFrais);

	@Query("select distinct t.numeroContrat from TauxContrat t")
	Set<String> contratsRenseignes();

}
