package com.example.compteunique.rachat;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface DemandeRachatRepository extends JpaRepository<DemandeRachat, UUID> {

	/** Verrouillée jusqu'à la fin de la transaction : deux validations du même code ne passent qu'une fois les ordres. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DemandeRachat d where d.id = :id")
	Optional<DemandeRachat> verrouiller(@Param("id") UUID id);

	/** Blocage en cours après 3 codes faux : pour la cliente, sur tous ses rachats. */
	@Query("select max(d.bloqueJusquAu) from DemandeRachat d where d.customerId = :cliente "
			+ "and d.bloqueJusquAu > :maintenant")
	Optional<OffsetDateTime> blocageEnCours(@Param("cliente") UUID cliente,
			@Param("maintenant") OffsetDateTime maintenant);

	/** « À signer » dont le code a expiré, ou créées sans code demandé avant la limite : à abandonner. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DemandeRachat d where d.statut = 'A_SIGNER' and (d.codeEnvoyeLe < :codeAvant "
			+ "or (d.codeEnvoyeLe is null and d.creeLe < :creeeAvant))")
	List<DemandeRachat> aAbandonner(@Param("codeAvant") OffsetDateTime codeAvant,
			@Param("creeeAvant") OffsetDateTime creeeAvant);

	/** Signées dont tous les ordres ne sont pas encore calculés ou rejetés, de la plus ancienne à la plus récente. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from DemandeRachat d where d.statut = 'SIGNE' and d.traiteLe is null "
			+ "order by d.signeLe, d.id")
	List<DemandeRachat> aPayer();

	/** Rachats signés de la cliente, du plus ancien au plus récent. */
	@Query("select d from DemandeRachat d where d.statut = 'SIGNE' and d.customerId = :cliente "
			+ "order by d.signeLe, d.id")
	List<DemandeRachat> signes(@Param("cliente") UUID cliente);

	/** Rachats signés du contrat, du plus ancien au plus récent. */
	@Query("select d from DemandeRachat d where d.statut = 'SIGNE' and d.numeroContrat = :contrat "
			+ "order by d.signeLe, d.id")
	List<DemandeRachat> signesDuContrat(@Param("contrat") String numeroContrat);

}
