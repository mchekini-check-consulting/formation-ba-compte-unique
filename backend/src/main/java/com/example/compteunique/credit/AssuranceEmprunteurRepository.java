package com.example.compteunique.credit;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface AssuranceEmprunteurRepository extends JpaRepository<AssuranceEmprunteur, Long> {

	List<AssuranceEmprunteur> findByDossierIdOrderById(Long dossierId);

	@Query("select a.dossierId from AssuranceEmprunteur a where a.id = :id")
	Optional<Long> dossierDeLaDemande(Long id);

	/** Tout de suite, avant l'enregistrement du choix qui la remplace : une seule ligne par état et par dossier. */
	@Modifying
	@Query("delete from AssuranceEmprunteur a where a.id = :id")
	void effacer(Long id);

}
