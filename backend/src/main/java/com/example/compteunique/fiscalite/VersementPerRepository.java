package com.example.compteunique.fiscalite;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface VersementPerRepository extends JpaRepository<VersementPer, Long> {

	/** Verrou de la cliente jusqu'à la fin de la transaction (décision 1b : jamais deux fois le même plafond). */
	@Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:cliente, 315))) verrou", nativeQuery = true)
	long verrouillerCliente(@Param("cliente") String cliente);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select v from VersementPer v where v.origine = :origine and v.reference = :reference")
	Optional<VersementPer> verrouiller(@Param("origine") String origine, @Param("reference") String reference);

	/** CU-564 : versements déjà enregistrés comme signés, à ne pas reprendre. */
	@Query("select v.reference from VersementPer v where v.origine = :origine and v.statut = 'SIGNE'")
	Set<String> referencesSignees(@Param("origine") String origine);

	Optional<VersementPer> findByOrigineAndReference(String origine, String reference);

	/** CU-569 : versements signés dont un remboursement est déjà compté. */
	@Query("select v from VersementPer v where v.origine = :origine and v.statut = 'SIGNE' and v.montantRembourse > 0")
	List<VersementPer> rembourses(@Param("origine") String origine);

	/** CU-572 : années d'encaissement avec au moins un versement signé de la cliente. */
	@Query("select distinct v.annee from VersementPer v where v.customerId = :cliente and v.statut = 'SIGNE'")
	List<Integer> anneesSignees(@Param("cliente") UUID cliente);

	List<VersementPer> findByCustomerIdAndAnneeAndStatutOrderByDateEncaissementAscIdAsc(UUID customerId, int annee,
			String statut);

}
