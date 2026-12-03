package com.example.compteunique.versement;

import java.time.OffsetDateTime;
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

	/** Blocage en cours pour ce contrat (3 codes faux) : il vaut aussi pour une nouvelle saisie. */
	@Query("select max(v.bloqueJusquAu) from VersementLibre v where v.customerId = :cliente "
			+ "and v.numeroContrat = :contrat and v.bloqueJusquAu > :maintenant")
	Optional<OffsetDateTime> blocageEnCours(@Param("cliente") UUID cliente, @Param("contrat") String contrat,
			@Param("maintenant") OffsetDateTime maintenant);

	/** V9 : fiche signée dont une ligne a créé cet ordre (versement débité). */
	@Query("select v from VersementLibre v join v.lignes l where l.ordreId = :ordre and v.statut = 'SIGNE'")
	Optional<VersementLibre> parOrdre(@Param("ordre") UUID ordre);

}
