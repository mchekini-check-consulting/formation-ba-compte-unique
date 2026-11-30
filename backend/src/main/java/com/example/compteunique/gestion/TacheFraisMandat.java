package com.example.compteunique.gestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * CU-314 / CU-338 (PO, 30/11/2026) : calcule les frais du mandat de l'année dès que la date métier atteint le 31/12, ou
 * au traitement suivant si elle l'a dépassé. Une seule fois par contrat et par année : relancé, il ne recalcule rien.
 */
@Component
class TacheFraisMandat {

	private static final Logger log = LoggerFactory.getLogger(TacheFraisMandat.class);

	private final FraisDuMandat frais;

	TacheFraisMandat(FraisDuMandat frais) {
		this.frais = frais;
	}

	@Scheduled(fixedDelayString = "${app.gestion.frais-mandat-ms:60000}",
			initialDelayString = "${app.gestion.frais-mandat-ms:60000}")
	@SuppressWarnings("PMD.AvoidCatchingGenericException") // un contrat en échec n'empêche pas les autres
	void verifier() {
		for (FraisDuMandat.Echeance echeance : frais.echeancesACalculer()) {
			try {
				frais.calculerAnnuel(echeance);
			} catch (RuntimeException erreur) {
				MDC.put("layer", "service");
				try {
					log.error("frais du mandat non calcules pour un contrat : {}", erreur.getClass().getSimpleName());
				} finally {
					MDC.remove("layer");
				}
			}
		}
	}

}
