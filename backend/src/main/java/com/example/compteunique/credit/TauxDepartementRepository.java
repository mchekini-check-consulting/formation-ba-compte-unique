package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

interface TauxDepartementRepository extends JpaRepository<TauxDepartement, Long> {

	/** Le dernier taux commencé ; il peut être terminé (jamais remplacé par un plus ancien). */
	Optional<TauxDepartement> findFirstByDepartementAndDateDebutLessThanEqualOrderByDateDebutDesc(String departement,
			LocalDate jour);

}
