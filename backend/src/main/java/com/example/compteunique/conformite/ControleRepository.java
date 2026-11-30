package com.example.compteunique.conformite;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.Controle.Operation;
import com.example.compteunique.conformite.Controle.Statut;

interface ControleRepository extends JpaRepository<Controle, Long> {

	Optional<Controle> findFirstBySouscriptionIdOrderByIdDesc(Long souscriptionId);

	Optional<Controle> findFirstByCustomerIdAndOperationAndProduitOrderByIdDesc(UUID customerId, Operation operation,
			Produit produit);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Controle> findWithLockById(Long id);

	List<Controle> findTop100ByStatutInAndClosLeIsNullOrderByIdDesc(Collection<Statut> statuts);

	List<Controle> findTop50ByDecideLeIsNotNullOrderByDecideLeDesc();

}
