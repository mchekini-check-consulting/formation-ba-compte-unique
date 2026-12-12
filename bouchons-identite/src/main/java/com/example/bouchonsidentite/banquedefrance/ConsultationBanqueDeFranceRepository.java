package com.example.bouchonsidentite.banquedefrance;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ConsultationBanqueDeFranceRepository extends JpaRepository<ConsultationBanqueDeFrance, Long> {

	/** Les 100 dernières consultations, les plus récentes d'abord. */
	List<ConsultationBanqueDeFrance> findTop100ByOrderByConsulteLeDescIdDesc();

	/** Les consultations d'une demande, les plus récentes d'abord. */
	List<ConsultationBanqueDeFrance> findByDemandeIdOrderByConsulteLeDescIdDesc(String demandeId);

}
