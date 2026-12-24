package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

interface TarifOutreMerRepository extends JpaRepository<TarifOutreMer, Long> {

	/** Le dernier tarif commencé ; il peut être terminé (jamais remplacé par un plus ancien). */
	Optional<TarifOutreMer> findFirstByDepartementAndDateDebutLessThanEqualOrderByDateDebutDesc(String departement,
			LocalDate jour);

}
