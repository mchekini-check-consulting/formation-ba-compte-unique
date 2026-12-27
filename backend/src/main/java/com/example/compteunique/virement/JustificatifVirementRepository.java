package com.example.compteunique.virement;

import java.util.Collection;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JustificatifVirementRepository extends JpaRepository<JustificatifVirement, Long> {

	@Query("select coalesce(sum(j.taille), 0) from JustificatifVirement j")
	long placeTotale();

	@Query("select j.demandeId from JustificatifVirement j where j.demandeId in :demandes")
	Set<Long> presents(@Param("demandes") Collection<Long> demandes);

	@Modifying
	@Query("delete from JustificatifVirement j where j.demandeId = :demande")
	void effacer(@Param("demande") Long demande);

}
