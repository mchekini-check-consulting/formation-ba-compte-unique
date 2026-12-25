package com.example.compteunique.credit;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.FichierDocument.Format;

interface FichierDocumentRepository extends JpaRepository<FichierDocument, Long> {

	/** Tout sauf le contenu : la liste ne le charge jamais. */
	record Resume(Long id, Long documentId, byte[] nom, Format format, int taille, int versionCle, OffsetDateTime deposeLe) {
	}

	/** À qui est ce fichier. */
	record Proprietaire(Long documentId, Long dossierId, UUID customerId, TypeDocument type) {
	}

	@Query("""
			select new com.example.compteunique.credit.FichierDocumentRepository$Resume(f.id, f.documentId, f.nom, f.format,
			 f.taille, f.versionCle, f.deposeLe)
			from FichierDocument f, DocumentImmobilier d where d.id = f.documentId and d.dossierId = :dossierId order by f.id""")
	List<Resume> resumes(Long dossierId);

	@Query("""
			select new com.example.compteunique.credit.FichierDocumentRepository$Proprietaire(d.id, d.dossierId, i.customerId, d.type)
			from FichierDocument f, DocumentImmobilier d, DossierImmobilier i
			where f.id = :id and d.id = f.documentId and i.id = d.dossierId""")
	Optional<Proprietaire> proprietaire(Long id);

	long countByDocumentId(Long documentId);

	@Modifying
	@Query("delete from FichierDocument f where f.documentId = :documentId")
	void effacerDuDocument(Long documentId);

	@Modifying
	@Query("delete from FichierDocument f where f.id = :id")
	void effacer(Long id);

	/** Un enregistrement à la fois, jusqu'à la fin de la transaction : les limites de place restent exactes. */
	@Query(value = "select 1 from pg_advisory_xact_lock(604)", nativeQuery = true)
	Integer verrouillerPlace();

	@Query("select coalesce(sum(f.taille), 0) from FichierDocument f")
	long placeTotale();

	@Query("select coalesce(sum(f.taille), 0) from FichierDocument f, DocumentImmobilier d where d.id = f.documentId and d.dossierId = :dossierId")
	long placeDuDossier(Long dossierId);

}
