package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

interface DossierImmobilierRepository extends JpaRepository<DossierImmobilier, Long> {

	List<DossierImmobilier> findByCustomerIdOrderByIdDesc(UUID customerId);

	Optional<DossierImmobilier> findByIdAndCustomerId(Long id, UUID customerId);

	/** Deux onglets : la seconde modification attend la première, puis compare les versions. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DossierImmobilier d where d.id = :id and d.customerId = :customerId")
	Optional<DossierImmobilier> verrouiller(Long id, UUID customerId);

	/** Les tables reliées suivent (on delete cascade). */
	@Modifying
	@Query(value = "delete from credit.dossier_immobilier where efface_le <= :jour", nativeQuery = true)
	int effacerAu(LocalDate jour);

}
