package com.example.compteunique.registre;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface PurgeTestRepository extends JpaRepository<PurgeTest, Long> {

	List<PurgeTest> findTop10ByOrderByIdDesc();

}
