package com.example.compteunique.tarifs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface JournalRepriseRepository extends JpaRepository<JournalReprise, Long> {

	List<JournalReprise> findTop20ByOrderByIdDesc();

}
