package com.example.compteunique.fiscalite;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SituationFiscaleRepository extends JpaRepository<SituationFiscale, Long> {

	/** Historique de la cliente, de la plus récente à la plus ancienne (la première est en vigueur). */
	List<SituationFiscale> findByCustomerIdOrderBySaisieLeDescIdDesc(UUID customerId);

}
