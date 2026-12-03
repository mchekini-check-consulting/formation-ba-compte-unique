package com.example.compteunique.gestion;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface RepartitionLibreRepository extends JpaRepository<RepartitionLibre, RepartitionLibre.Cle> {

	List<RepartitionLibre> findByNumeroContratOrderByRang(String numeroContrat);

	@Modifying(flushAutomatically = true)
	@Query("delete from RepartitionLibre r where r.numeroContrat = :contrat")
	void supprimer(@Param("contrat") String numeroContrat);

}
