package com.example.compteunique.virement;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** CU-707 : chaque minute, demandes sans réponse du conseiller à la date limite. Avec 2 serveurs, un seul agit. */
@Component
class TacheRetardsConseiller {

	private static final Logger log = LoggerFactory.getLogger(TacheRetardsConseiller.class);

	private final DemandesVirement demandes;

	TacheRetardsConseiller(DemandesVirement demandes) {
		this.demandes = demandes;
	}

	@Scheduled(fixedDelayString = "${app.virements.retards-ms:60000}", initialDelayString = "${app.virements.retards-ms:60000}")
	void verifier() {
		MDC.put("layer", "service");
		try {
			demandes.traiterRetards();
		} catch (RuntimeException erreur) {
			log.error("traitement des demandes de virement en retard interrompu : {}", erreur.getClass().getSimpleName());
		} finally {
			MDC.remove("layer");
		}
	}

}
