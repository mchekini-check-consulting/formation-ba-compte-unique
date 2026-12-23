package com.example.compteunique.dossier;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RepriseDossierRepository extends JpaRepository<RepriseDossier, Long> {

	boolean existsByReference(String reference);

	Optional<RepriseDossier> findByReferenceAndCreeeLeAfter(String reference, OffsetDateTime limite);

	/** Outils de recette (/test/presence) : reprises parmi ces références. */
	List<RepriseDossier> findByReferenceInAndCreeeLeAfter(Collection<String> references, OffsetDateTime limite);

	@Modifying
	@Query("delete from RepriseDossier r where r.reference = :reference")
	void effacer(@Param("reference") String reference);

	@Modifying
	@Query("delete from RepriseDossier r where r.dossierId = :dossierId")
	void effacerCellesDuDossier(@Param("dossierId") Long dossierId);

	@Modifying
	@Query("delete from RepriseDossier r where r.creeeLe <= :limite")
	int effacerAvant(@Param("limite") OffsetDateTime limite);

}
