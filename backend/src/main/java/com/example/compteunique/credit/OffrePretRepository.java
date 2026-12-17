package com.example.compteunique.credit;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// CU-368 : offres de prêt, une par demande acceptée.
public interface OffrePretRepository extends JpaRepository<OffrePret, Long> {

	Optional<OffrePret> findByDemandeId(Long demandeId);

}
