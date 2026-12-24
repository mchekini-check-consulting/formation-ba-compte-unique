package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.compteunique.datemetier.DateMetier;

// CU-600 : tâche quotidienne, une fois par jour métier (vérifiée chaque minute, comme TacheRevalidationProfils) : efface les
// dossiers sans modification depuis 6 mois. Avancer la date métier la déclenche. Avec 2 réplicas, la relancer est sans effet.
@Component
class EffacementDossiersImmobiliers {

	private static final Logger log = LoggerFactory.getLogger(EffacementDossiersImmobiliers.class);

	private final DossierImmobilierRepository dossiers;
	private final DateMetier dateMetier;
	private final TransactionTemplate transaction;
	private final AtomicReference<LocalDate> dernierJour = new AtomicReference<>();

	EffacementDossiersImmobiliers(DossierImmobilierRepository dossiers, DateMetier dateMetier,
			TransactionTemplate transaction) {
		this.dossiers = dossiers;
		this.dateMetier = dateMetier;
		this.transaction = transaction;
	}

	@Scheduled(fixedDelayString = "${app.credit.effacement-dossiers-ms:60000}",
			initialDelayString = "${app.credit.effacement-dossiers-ms:60000}")
	void verifier() {
		MDC.put("layer", "service");
		try {
			LocalDate jour = dateMetier.aujourdhui();
			if (!jour.equals(dernierJour.get())) {
				effacer(jour);
				dernierJour.set(jour);
			}
		} catch (RuntimeException erreur) {
			log.error("effacement des dossiers de prêt immobilier interrompu : {}", erreur.getClass().getSimpleName());
		} finally {
			MDC.remove("layer");
		}
	}

	void effacer(LocalDate jour) {
		Integer effaces = transaction.execute(t -> dossiers.effacerAu(jour));
		log.info("dossiers de prêt immobilier effacés : {}", effaces);
	}

}
