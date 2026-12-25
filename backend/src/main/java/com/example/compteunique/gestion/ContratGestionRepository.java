package com.example.compteunique.gestion;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface ContratGestionRepository extends JpaRepository<ContratGestion, Long> {

	/** Verrou pendant un changement de mode : deux choix simultanés ne se mélangent pas. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ContratGestion> findWithLockByNumeroContrat(String numeroContrat);

	Optional<ContratGestion> findByNumeroContrat(String numeroContrat);

	List<ContratGestion> findTop50ByOrderByIdDesc();

	List<ContratGestion> findAllByOrderByIdAsc();

	List<ContratGestion> findByModeOrderByNumeroContrat(ModeGestion mode);

	/** Lot 4 : contrats PER et assurance vie de la cliente, du plus ancien au plus récent pour un même produit. */
	List<ContratGestion> findByCustomerIdOrderByProduitAscIdAsc(UUID customerId);

}
