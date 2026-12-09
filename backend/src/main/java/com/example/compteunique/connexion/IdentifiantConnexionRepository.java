package com.example.compteunique.connexion;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdentifiantConnexionRepository extends JpaRepository<IdentifiantConnexion, Long> {

	Optional<IdentifiantConnexion> findByIdentifiant(String identifiant);

	boolean existsByIdentifiant(String identifiant);

	/** CU-543 : clé interne de la cliente (customer_id de son compte), pour les lignes de connexion. */
	@Query("select c.customerId from Compte c where c.identifiantConnexionId = :identifiantConnexionId")
	Optional<UUID> cliente(@Param("identifiantConnexionId") Long identifiantConnexionId);

}
