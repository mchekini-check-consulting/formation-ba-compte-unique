package com.example.compteunique.arbitrage;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DemandeArbitrageRepository extends JpaRepository<DemandeArbitrage, UUID> {

	List<DemandeArbitrage> findByNumeroContratOrderByDemandeLeDesc(String numeroContrat);

}
