package com.example.compteunique.versement;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SignatureVersementRepository extends JpaRepository<SignatureVersement, Long> {

	List<SignatureVersement> findByVersementIdOrderByIdAsc(UUID versementId);

}
