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
// dossiers sans modification depuis 6 mois, puis (CU-602) les situations sans dossier déclarées il y a 12 mois. Avancer la date métier la déclenche. Avec 2 réplicas, la relancer est sans effet.
@Component
class EffacementDossiersImmobiliers {

	private static final Logger log = LoggerFactory.getLogger(EffacementDossiersImmobiliers.class);

	private final DossierImmobilierRepository dossiers;
	private final SituationDeclareeRepository situations;
	private final DateMetier dateMetier;
	private final TransactionTemplate transaction;
	private final AtomicReference<LocalDate> dernierJour = new AtomicReference<>();

	EffacementDossiersImmobiliers(DossierImmobilierRepository dossiers, SituationDeclareeRepository situations,
			DateMetier dateMetier, TransactionTemplate transaction) {
		this.dossiers = dossiers;
		this.situations = situations;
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
		transaction.executeWithoutResult(t -> {
			dossiers.tracerEffacement(jour, dateMetier.maintenant().toOffsetDateTime());
			int effaces = dossiers.effacerAu(jour);
			log.info("prêt immobilier : {} dossiers et {} situations sans dossier effacés", effaces,
					situations.effacerSansDossierAu(jour));
		});
	}

}
