package com.example.compteunique.credit;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

interface DossierImmobilierRepository extends JpaRepository<DossierImmobilier, Long> {

	List<DossierImmobilier> findByCustomerIdOrderByIdDesc(UUID customerId);

	Optional<DossierImmobilier> findByIdAndCustomerId(Long id, UUID customerId);

	/** Deux onglets : la seconde modification attend la première, puis compare les versions. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DossierImmobilier d where d.id = :id and d.customerId = :customerId")
	Optional<DossierImmobilier> verrouiller(Long id, UUID customerId);

	/** CU-604 : trace des documents qui vont disparaître avec leur dossier, à écrire juste avant de l'effacer. */
	@Modifying
	@Query(value = """
			insert into credit.acces_document (survenu_le, acces, resultat, dossier_id, type_document)
			select :quand, 'SUPPRESSION', 'REUSSI', d.dossier_id, d.type from credit.document_immobilier d
			where d.dossier_id = :id""", nativeQuery = true)
	void tracerSuppression(long id, OffsetDateTime quand);

	@Modifying
	@Query(value = """
			insert into credit.acces_document (survenu_le, acces, resultat, dossier_id, type_document)
			select :quand, 'EFFACEMENT', 'REUSSI', d.dossier_id, d.type from credit.document_immobilier d
			join credit.dossier_immobilier i on i.id = d.dossier_id where i.efface_le <= :jour""", nativeQuery = true)
	void tracerEffacement(LocalDate jour, OffsetDateTime quand);

	/** Les tables reliées suivent (on delete cascade), documents compris. */
	@Modifying
	@Query(value = "delete from credit.dossier_immobilier where efface_le <= :jour", nativeQuery = true)
	int effacerAu(LocalDate jour);

}
