package com.example.compteunique.ordres;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface JournalRetraitRepository extends JpaRepository<JournalRetrait, Long> {

	List<JournalRetrait> findTop10ByOrderByIdDesc();

}
