package com.example.compteunique.credit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

// CU-368 : offres de prêt, une par demande acceptée.
public interface OffrePretRepository extends JpaRepository<OffrePret, Long> {

	Optional<OffrePret> findByDemandeId(Long demandeId);

	/** CU-354 : offres de la cliente, pour la vue 360. */
	List<OffrePret> findByCustomerIdOrderByIdAsc(UUID customerId);

}
