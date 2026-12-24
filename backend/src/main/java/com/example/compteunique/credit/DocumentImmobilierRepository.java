package com.example.compteunique.credit;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;

interface DocumentImmobilierRepository extends JpaRepository<DocumentImmobilier, Long> {

	List<DocumentImmobilier> findByDossierIdOrderById(Long dossierId);

	Optional<DocumentImmobilier> findByDossierIdAndTypeAndReference(Long dossierId, TypeDocument type, long reference);

	@Query("select d.dossierId from DocumentImmobilier d where d.id = :id")
	Optional<Long> dossierDuDocument(long id);

}
