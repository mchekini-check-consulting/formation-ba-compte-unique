package com.example.compteunique.souscription;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface RepartitionChoisieRepository extends JpaRepository<RepartitionChoisie, Long> {

	List<RepartitionChoisie> findBySouscriptionIdOrderByRang(Long souscriptionId);

	/** La répartition saisie remplace la précédente tant que le contrat n'est pas signé. */
	@Modifying
	@Query("delete from RepartitionChoisie r where r.souscriptionId = :souscriptionId")
	void supprimer(@Param("souscriptionId") Long souscriptionId);

}
