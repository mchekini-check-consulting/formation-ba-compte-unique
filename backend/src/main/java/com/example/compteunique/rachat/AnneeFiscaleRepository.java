package com.example.compteunique.rachat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.compteunique.rachat.AnneeFiscale.Cle;

import jakarta.persistence.LockModeType;

interface AnneeFiscaleRepository extends JpaRepository<AnneeFiscale, Cle> {

	/** Deux créations simultanées n'en font qu'une. */
	@Modifying
	@Query(value = "insert into rachat.annee_fiscale (customer_id, annee) values (:cliente, :annee) "
			+ "on conflict do nothing", nativeQuery = true)
	void creerSiAbsente(@Param("cliente") UUID cliente, @Param("annee") int annee);

	/** Verrouillée jusqu'à la fin de la transaction : un abattement n'est jamais utilisé deux fois. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from AnneeFiscale a where a.cle = :cle")
	Optional<AnneeFiscale> verrouiller(@Param("cle") Cle cle);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	List<AnneeFiscale> findByOptionRachatId(UUID rachat);

}
