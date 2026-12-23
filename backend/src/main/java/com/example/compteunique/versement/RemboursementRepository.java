package com.example.compteunique.versement;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RemboursementRepository extends JpaRepository<Remboursement, UUID> {

	List<Remboursement> findByNumeroContrat(String numeroContrat);

	List<Remboursement> findByStatutIn(Collection<String> statuts);

}
