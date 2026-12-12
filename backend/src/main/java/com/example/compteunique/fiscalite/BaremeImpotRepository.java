package com.example.compteunique.fiscalite;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface BaremeImpotRepository extends JpaRepository<BaremeImpot, Long> {

	/** Tranches d'une année de revenus, de la plus basse à la plus haute. */
	List<BaremeImpot> findByAnneeRevenusOrderByDebutEurosAsc(int anneeRevenus);

	List<BaremeImpot> findAllByOrderByAnneeRevenusDescDebutEurosAsc();

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from BaremeImpot b where b.anneeRevenus = :annee")
	void supprimerAnnee(int annee);

}
