package com.example.compteunique.registre;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

interface JourneeRepository extends JpaRepository<Journee, LocalDate> {

	/** Dernier instantané calculé. */
	Optional<Journee> findFirstByCalculeeLeIsNotNullOrderByCalculeeLeDesc();

}
