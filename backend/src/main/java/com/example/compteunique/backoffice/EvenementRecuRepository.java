package com.example.compteunique.backoffice;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Limit;
import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface EvenementRecuRepository extends JpaRepository<EvenementRecu, Long> {

	List<EvenementRecu> findTop50ByOrderByIdDesc();

	/** Recherche de la page de test : type vide, tous ; dates comprises dans l'intervalle. */
	@Query("select e from EvenementRecu e where (:type = '' or e.type = :type) and e.dateMetier between :du and :au"
			+ " order by e.id desc")
	List<EvenementRecu> chercher(@Param("type") String type, @Param("du") LocalDate du, @Param("au") LocalDate au,
			Limit limite);

	@Query("select distinct e.type from EvenementRecu e order by e.type")
	List<String> types();

}
