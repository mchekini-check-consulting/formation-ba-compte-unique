package com.example.compteunique.recette;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface ModificationRepository extends JpaRepository<Modification, Long> {

	List<Modification> findTop100ByOrderByIdDesc();

}
