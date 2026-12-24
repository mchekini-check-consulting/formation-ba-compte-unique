package com.example.compteunique.credit;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface BaremeRepository extends JpaRepository<Bareme, Long> {

	/**
	 * Du plus récent au plus ancien. Toujours filtré par types connus : pendant un déploiement, l'ancienne version ne lit
	 * pas les types ajoutés par la nouvelle.
	 */
	List<Bareme> findByTypeInOrderByDateDebutDescIdDesc(Collection<TypeBareme> types);

	List<Bareme> findByDeTestTrueAndRetireeLeIsNullAndTypeIn(Collection<TypeBareme> types);

	/** Une seule alerte même si deux visiteuses arrivent ensemble : faux si une autre transaction alerte déjà. */
	@Query(value = "select pg_try_advisory_xact_lock(584)", nativeQuery = true)
	boolean verrouillerAlerte();

}
