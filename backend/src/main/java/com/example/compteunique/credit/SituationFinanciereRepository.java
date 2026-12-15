package com.example.compteunique.credit;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SituationFinanciereRepository extends JpaRepository<SituationFinanciere, Long> {

	/** CU-363 : la déclaration la plus récente de la cliente, qui remplace les précédentes. */
	Optional<SituationFinanciere> findFirstByCustomerIdOrderByIdDesc(UUID customerId);

}
