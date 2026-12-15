package com.example.compteunique.livreta;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// CU-41 : virements exceptionnels vers le Livret A.
public interface VirementLivretARepository extends JpaRepository<VirementLivretA, Long> {

	Optional<VirementLivretA> findByIdAndLivretAId(Long id, Long livretAId);

	List<VirementLivretA> findByLivretAIdAndStatut(Long livretAId, String statut);

	/** Blocage en cours (3e code erroné il y a moins de 30 minutes), le plus long d'abord. */
	Optional<VirementLivretA> findFirstByLivretAIdAndBloqueJusquAuAfterOrderByBloqueJusquAuDesc(Long livretAId,
			OffsetDateTime maintenant);

}
