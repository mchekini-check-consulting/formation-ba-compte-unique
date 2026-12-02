package com.example.compteunique.livreta;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// CU-34 : Livrets A ouverts à la signature.
public interface LivretARepository extends JpaRepository<LivretA, Long> {

	/** Livret A ouvert par une demande (vide tant qu'elle n'est pas signée). */
	Optional<LivretA> findByDemandeId(Long demandeId);

}
