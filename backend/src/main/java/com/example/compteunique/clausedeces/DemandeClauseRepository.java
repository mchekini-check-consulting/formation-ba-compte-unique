package com.example.compteunique.clausedeces;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface DemandeClauseRepository extends JpaRepository<DemandeClause, UUID> {

	/** Verrouillée jusqu'à la fin de la transaction : un double clic sur « Signer » ne crée qu'une version. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DemandeClause d where d.id = :id")
	Optional<DemandeClause> verrouiller(@Param("id") UUID id);

	/** Blocage en cours après 3 codes faux : pour la cliente, sur les clauses de tous ses contrats. */
	@Query("select max(d.bloqueJusquAu) from DemandeClause d where d.customerId = :cliente "
			+ "and d.bloqueJusquAu > :maintenant")
	Optional<OffsetDateTime> blocageEnCours(@Param("cliente") UUID cliente,
			@Param("maintenant") OffsetDateTime maintenant);

	/** « À signer » dont le code a expiré, ou créées sans code demandé avant la limite : à abandonner. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DemandeClause d where d.statut = 'A_SIGNER' and (d.codeEnvoyeLe < :codeAvant "
			+ "or (d.codeEnvoyeLe is null and d.creeLe < :creeeAvant))")
	List<DemandeClause> aAbandonner(@Param("codeAvant") OffsetDateTime codeAvant,
			@Param("creeeAvant") OffsetDateTime creeeAvant);

}
