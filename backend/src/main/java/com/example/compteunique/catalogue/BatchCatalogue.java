package com.example.compteunique.catalogue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.datemetier.DateMetier;

// CU-381 (TECH-13) : déclenchement nocturne. Vérifie chaque minute la date métier (TECH-12) : un jour ouvré, dès
// l'heure du batch (app.catalogue.heure, 2 h), le chargement s'exécute pour ce jour.
// TECH-18 : après un échec, nouvel essai toutes les 15 minutes jusqu'à 11 h ; puis, dans la même minute, les contrôles
// (rien chargé à l'heure limite, aucune tentative à 3 h, calendrier de l'année suivante). Le chargement passe toujours
// avant les contrôles : après un redémarrage, il est tenté avant de signaler qu'il n'a pas eu lieu.
// Suivre la date métier (et non l'horloge du serveur) permet aux testeuses de déclencher le batch en l'avançant.
@Component
class BatchCatalogue {

	private static final Logger log = LoggerFactory.getLogger(BatchCatalogue.class);

	private final ChargementCatalogue chargement;
	private final DateMetier dateMetier;
	private final SimulationBatch simulation;

	BatchCatalogue(ChargementCatalogue chargement, DateMetier dateMetier, SimulationBatch simulation) {
		this.chargement = chargement;
		this.dateMetier = dateMetier;
		this.simulation = simulation;
	}

	@Scheduled(fixedDelayString = "${app.catalogue.verification-ms:60000}",
			initialDelayString = "${app.catalogue.verification-ms:60000}")
	void verifier() {
		try {
			if (!simulation.estBloque() && chargement.aTenter(dateMetier.maintenant())) {
				chargement.lancer(Declenchement.AUTOMATIQUE);
			}
		} catch (RuntimeException erreur) {
			interrompu("batch catalogue interrompu : {}", erreur);
		}
		try {
			chargement.controler();
		} catch (RuntimeException erreur) {
			interrompu("controle du batch catalogue interrompu : {}", erreur);
		}
	}

	private static void interrompu(String message, RuntimeException erreur) {
		MDC.put("layer", "service");
		try {
			log.error(message, erreur.getClass().getSimpleName());
		} finally {
			MDC.remove("layer");
		}
	}

}
