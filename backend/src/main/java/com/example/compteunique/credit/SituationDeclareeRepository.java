package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

interface SituationDeclareeRepository extends JpaRepository<SituationDeclaree, UUID> {

	/** Première déclaration : la ligne existe avant d'être verrouillée, même avec deux onglets en même temps. */
	@Modifying
	@Query(value = """
			insert into credit.situation_declaree (customer_id, version, efface_le) values (:cliente, 0, :effaceLe)
			on conflict do nothing""", nativeQuery = true)
	void creerSiAbsente(UUID cliente, LocalDate effaceLe);

	/** Deux onglets : la seconde déclaration attend la première, puis compare les versions. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from SituationDeclaree s where s.customerId = :cliente")
	Optional<SituationDeclaree> verrouiller(UUID cliente);

	/** Numéro fixe d'un nouveau salaire (CU-604), jamais réutilisé. */
	@Query(value = "select nextval('credit.salaire_numero')", nativeQuery = true)
	long nouveauNumeroSalaire();

	/** Seulement sans aucun dossier ; les tables reliées suivent (on delete cascade). */
	@Modifying
	@Query(value = """
			delete from credit.situation_declaree s where s.efface_le <= :jour
			and not exists (select 1 from credit.dossier_immobilier d where d.customer_id = s.customer_id)""", nativeQuery = true)
	int effacerSansDossierAu(LocalDate jour);

}
