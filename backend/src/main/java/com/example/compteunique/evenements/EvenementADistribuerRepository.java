package com.example.compteunique.evenements;

import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Limit;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface EvenementADistribuerRepository extends JpaRepository<EvenementADistribuer, Long> {

	/** Événements pas encore publiés, dans l'ordre d'enregistrement (l'ordre d'un même contrat est conservé). */
	@Query(value = "select * from evenements.a_distribuer where publie_le is null order by id limit 100",
			nativeQuery = true)
	List<EvenementADistribuer> enAttente();

	List<EvenementADistribuer> findTop50ByOrderByIdDesc();

	/** Recherche de la page de test : type vide, tous ; dates comprises dans l'intervalle. */
	@Query("select e from EvenementADistribuer e where (:type = '' or e.type = :type) and e.dateMetier between :du and :au"
			+ " order by e.id desc")
	List<EvenementADistribuer> chercher(@Param("type") String type, @Param("du") LocalDate du, @Param("au") LocalDate au,
			Limit limite);

	@Query("select distinct e.type from EvenementADistribuer e order by e.type")
	List<String> types();

	Optional<EvenementADistribuer> findByEvenementId(UUID evenementId);

	/**
	 * Un seul relais à la fois, même avec 2 réplicas (preprod, prod) : sinon deux relais pourraient publier les
	 * événements d'un même contrat dans le désordre. Verrou PostgreSQL libéré à la fin de la transaction.
	 */
	@Query(value = "select pg_try_advisory_xact_lock(382)", nativeQuery = true)
	boolean verrouiller();

}
