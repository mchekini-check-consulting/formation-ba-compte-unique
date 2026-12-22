package com.example.compteunique.rachat;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface PaiementRepository extends JpaRepository<Paiement, Long> {

	List<Paiement> findByRachatIdOrderByJourExecution(UUID rachat);

	@Query("select p.id from Paiement p where p.statut = 'A_VERSER' order by p.id")
	List<Long> aVerser();

	/** Verrouillé jusqu'à la fin de la transaction : un virement n'est crédité qu'une fois. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Paiement p where p.id = :id")
	Optional<Paiement> verrouiller(@Param("id") Long id);

	/** Virements d'une nuit précédente restés sans réponse du contrôle : à verser de nouveau. */
	@Modifying
	@Query("update Paiement p set p.statut = 'A_VERSER' where p.statut = 'A_REPRENDRE' "
			+ "and p.jourExecution < :jour")
	int reprendre(@Param("jour") LocalDate jour);

}
