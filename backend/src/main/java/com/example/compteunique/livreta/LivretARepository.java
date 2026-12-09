package com.example.compteunique.livreta;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

// CU-34 : Livrets A ouverts à la signature.
public interface LivretARepository extends JpaRepository<LivretA, Long> {

	/** Livret A ouvert par une demande (vide tant qu'elle n'est pas signée). */
	Optional<LivretA> findByDemandeId(Long demandeId);

	/** CU-37 : Livret A de la cliente (un seul par cliente, US-27 : jamais celui d'une autre). */
	Optional<LivretA> findByCustomerId(UUID customerId);

}
