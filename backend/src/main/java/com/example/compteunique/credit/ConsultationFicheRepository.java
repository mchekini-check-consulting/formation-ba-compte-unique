package com.example.compteunique.credit;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ConsultationFicheRepository extends JpaRepository<ConsultationFiche, Long> {

	/** CU-357 : dernière ouverture de cette version de la fiche d'une simulation de la cliente. */
	Optional<ConsultationFiche> findFirstByCustomerIdAndSimulationIdAndVersionFicheOrderByIdDesc(UUID customerId,
			long simulationId, String versionFiche);

	/** CU-357, pour CU-366 : la case « J'ai lu la fiche d'information » a été cochée pour cette simulation. */
	boolean existsByCustomerIdAndSimulationIdAndVersionFicheAndCocheeLeIsNotNull(UUID customerId, long simulationId,
			String versionFiche);

}
