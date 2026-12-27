package com.example.compteunique.virement;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.compteunique.virement.DemandeVirement.Statut;

import jakarta.persistence.LockModeType;

public interface DemandeVirementRepository extends JpaRepository<DemandeVirement, Long> {

	List<DemandeVirement> findByCustomerIdOrderByIdDesc(UUID customerId);

	Optional<DemandeVirement> findByCustomerIdAndCle(UUID customerId, UUID cle);

	boolean existsByIdAndCustomerId(Long id, UUID customerId);

	List<DemandeVirement> findByStatutOrderById(Statut statut);

	List<DemandeVirement> findTop100ByStatutNotOrderByIdDesc(Statut statut);

	@Query("select d.id from DemandeVirement d where d.statut = 'BLOQUE' and d.echeance <= :maintenant order by d.id")
	List<Long> enRetard(@Param("maintenant") OffsetDateTime maintenant);

	/** Tout changement de statut passe par ici : la première action gagne, la suivante voit le nouveau statut. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DemandeVirement d where d.id = :id")
	Optional<DemandeVirement> verrouiller(@Param("id") Long id);

}
