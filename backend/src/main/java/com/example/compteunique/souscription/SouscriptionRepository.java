package com.example.compteunique.souscription;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.compteunique.catalogue.CatalogueService.Produit;

interface SouscriptionRepository extends JpaRepository<Souscription, Long> {

	Optional<Souscription> findByNumeroContrat(String numeroContrat);

	boolean existsByNumeroContrat(String numeroContrat);

	/** CU-705 : au plus une souscription en cours par cliente et par produit (index unique, V84). */
	Optional<Souscription> findByCustomerIdAndProduitAndStatut(UUID customerId, Produit produit, String statut);

	Optional<Souscription> findFirstByCustomerIdAndProduitOrderByIdDesc(UUID customerId, Produit produit);

	/** CU-705 : verrou jusqu'à la fin de la transaction : deux souscriptions commencées ensemble n'en font qu'une. */
	@Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:cliente, 705))) verrou", nativeQuery = true)
	long verrouillerCliente(@Param("cliente") String cliente);

	/** CU-564 : souscriptions signées de ce produit. */
	List<Souscription> findByProduitAndSigneeLeNotNull(Produit produit);

	/** Lue verrouillée : deux saisies de code simultanées ne comptent pas un seul code erroné. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Souscription> findWithLockByCustomerIdAndProduitAndStatut(UUID customerId, Produit produit, String statut);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Souscription> findWithLockById(Long id);

}
