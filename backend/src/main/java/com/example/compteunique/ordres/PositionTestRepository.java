package com.example.compteunique.ordres;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PositionTestRepository extends JpaRepository<PositionTest, Long> {

	List<PositionTest> findByNumeroContratAndCodeIsin(String numeroContrat, String codeIsin);

	List<PositionTest> findByNumeroContrat(String numeroContrat);

	@Query("select distinct p.numeroContrat from PositionTest p")
	List<String> contrats();

	List<PositionTest> findTop50ByOrderByIdDesc();

}
