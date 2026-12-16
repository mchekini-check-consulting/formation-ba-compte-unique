package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.catalogue.JournalBatch.Statut;

interface JournalBatchRepository extends JpaRepository<JournalBatch, Long> {

	boolean existsByDateMetierAndStatut(LocalDate dateMetier, Statut statut);

	boolean existsByDateMetierAndDeclenchementAndStatut(LocalDate dateMetier, Declenchement declenchement,
			Statut statut);

	boolean existsByDateMetierAndDeclenchementIn(LocalDate dateMetier, Collection<Declenchement> declenchements);

	/** TECH-18 : dernière tentative du jour (automatique ou manuelle), pour le délai avant le nouvel essai. */
	Optional<JournalBatch> findFirstByDateMetierAndDeclenchementInOrderByIdDesc(LocalDate dateMetier,
			Collection<Declenchement> declenchements);

	List<JournalBatch> findTop20ByOrderByIdDesc();

	/**
	 * Une seule exécution à la fois, même avec 2 réplicas (preprod, prod) : verrou PostgreSQL libéré à la fin de la
	 * transaction. TECH-18 : les contrôles prennent le même verrou, pour ne jamais alerter deux fois.
	 */
	@Query(value = "select 1 from pg_advisory_xact_lock(381)", nativeQuery = true)
	Integer verrouiller();

}
