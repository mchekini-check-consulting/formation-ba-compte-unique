package com.example.compteunique.versement;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface VersementLibreRepository extends JpaRepository<VersementLibre, UUID> {

	/** Fiche verrouillée jusqu'à la fin de la transaction : deux validations du même code ne débitent qu'une fois. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select v from VersementLibre v where v.id = :id")
	Optional<VersementLibre> verrouiller(@Param("id") UUID id);

	/**
	 * Blocage en cours pour cette cliente (3 codes faux) : il vaut pour tous ses contrats et toute nouvelle signature
	 * (PO 03/12/2026).
	 */
	@Query("select max(v.bloqueJusquAu) from VersementLibre v where v.customerId = :cliente "
			+ "and v.bloqueJusquAu > :maintenant")
	Optional<OffsetDateTime> blocageEnCours(@Param("cliente") UUID cliente,
			@Param("maintenant") OffsetDateTime maintenant);

	/** Versements « à signer » dont le code a été envoyé avant cette limite (expiré) : à abandonner (PO 03/12/2026). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select v from VersementLibre v where v.statut = 'A_SIGNER' and v.codeEnvoyeLe < :limite")
	List<VersementLibre> codesExpires(@Param("limite") OffsetDateTime limite);

	/** Versements « à signer » sans code demandé, créés avant cette limite : à abandonner (PO 03/12/2026). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select v from VersementLibre v where v.statut = 'A_SIGNER' and v.codeEnvoyeLe is null "
			+ "and v.creeLe < :limite")
	List<VersementLibre> sansCodeAbandonnes(@Param("limite") OffsetDateTime limite);

	/** Suivi (PO 03/12/2026) : date d'encaissement des versements signés du contrat, par ordre créé (lecture seule). */
	@Query("select l.ordreId as ordreId, v.dateEncaissement as dateEncaissement from VersementLibre v join v.lignes l "
			+ "where v.numeroContrat = :contrat and v.statut = 'SIGNE' and l.ordreId is not null")
	List<Encaissement> encaissements(@Param("contrat") String numeroContrat);

	/** Ordre créé par un versement libre et date de son encaissement. */
	interface Encaissement {
		UUID getOrdreId();

		LocalDate getDateEncaissement();
	}

	/** V9 : fiche signée dont une ligne a créé cet ordre (versement débité). */
	@Query("select v from VersementLibre v join v.lignes l where l.ordreId = :ordre and v.statut = 'SIGNE'")
	Optional<VersementLibre> parOrdre(@Param("ordre") UUID ordre);

}
