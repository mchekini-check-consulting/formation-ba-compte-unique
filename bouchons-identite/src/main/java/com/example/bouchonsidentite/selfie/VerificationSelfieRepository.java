package com.example.bouchonsidentite.selfie;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.bouchonsidentite.document.StatutVerificationDocument;

public interface VerificationSelfieRepository extends JpaRepository<VerificationSelfie, Long> {

	/** Dossier dont la pièce a été vérifiée, sans résultat de selfie : date de la première pièce vérifiée. */
	record PresenceEnAttente(String dossierId, OffsetDateTime pieceVerifieeLe) {
	}

	Optional<VerificationSelfie> findTopByDossierIdOrderByIdDesc(String dossierId);

	/**
	 * Outils de recette (PO, 13/12/2026) : dossiers bloqués à la vérification de présence. Pièce vérifiée, aucun selfie
	 * conclusif (une indisponibilité technique laisse le dossier en attente), les plus récents d'abord.
	 */
	@Query("""
			select new com.example.bouchonsidentite.selfie.VerificationSelfieRepository$PresenceEnAttente(
			    d.dossierId, min(d.verifieLe))
			from VerificationDocument d
			where d.statut = :verifie
			  and not exists (select s.id from VerificationSelfie s
			                  where s.dossierId = d.dossierId and s.resultat <> :indisponible)
			group by d.dossierId
			order by min(d.verifieLe) desc""")
	List<PresenceEnAttente> presencesEnAttente(@Param("verifie") StatutVerificationDocument verifie,
			@Param("indisponible") ResultatSelfie indisponible, Limit limite);

}
