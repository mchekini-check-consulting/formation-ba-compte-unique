package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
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

	/** Décision 1 : parts déductibles déjà consommées dans l'année, versements signés de tous les PER de la cliente. */
	@Query("select coalesce(sum(v.partDeductible), 0) from VersementPer v where v.customerId = :cliente "
			+ "and v.annee = :annee and v.statut = 'SIGNE' and not (v.origine = :origine and v.reference = :reference)")
	BigDecimal deductiblesSignes(@Param("cliente") UUID cliente, @Param("annee") int annee,
			@Param("origine") String origine, @Param("reference") String reference);

	List<VersementPer> findByCustomerIdAndAnneeAndStatutOrderByDateEncaissementAscIdAsc(UUID customerId, int annee,
			String statut);

}
