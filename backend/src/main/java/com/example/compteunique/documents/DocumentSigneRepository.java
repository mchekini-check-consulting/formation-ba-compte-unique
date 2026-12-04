package com.example.compteunique.documents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

// CU-34 : documents signés de « Mes documents ».
public interface DocumentSigneRepository extends JpaRepository<DocumentSigne, Long> {

	/** Documents de la cliente, le plus récent d'abord. */
	List<DocumentSigne> findByCustomerIdOrderBySigneLeDescIdDesc(UUID customerId);

	/** Document de la cliente (vide s'il n'existe pas ou appartient à une autre cliente). */
	Optional<DocumentSigne> findByReferenceAndCustomerId(String reference, UUID customerId);

}
