package com.example.compteunique.gestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.tarifs.TauxDuContrat;

/**
 * CU-529 (CTR-01), reprise : chaque contrat sans taux enregistrés reçoit ceux en vigueur à sa création. Au démarrage,
 * puis toutes les 5 minutes (contrat créé par l'ancienne version du code pendant un déploiement). Rejouable sans doublon et
 * journalisée ; ne touche ni les ordres, ni les mouvements, ni les positions.
 * Filet de sécurité : un nouveau contrat reçoit ses taux dans la transaction de sa création. Après la première reprise, un
 * contrat trouvé sans taux est donc anormal : l'équipe est alertée (PO, 30/11/2026).
 */
@Component
public class RepriseTauxContrats {

	private static final Logger log = LoggerFactory.getLogger(RepriseTauxContrats.class);

	static final String ORIGINE_ALERTE = "Taux de frais du contrat";

	private final ContratGestionRepository contrats;
	private final TauxDuContrat taux;
	private final AlertesEquipe alertes;

	public RepriseTauxContrats(ContratGestionRepository contrats, TauxDuContrat taux, AlertesEquipe alertes) {
		this.contrats = contrats;
		this.taux = taux;
		this.alertes = alertes;
	}

	/** Résultat d'une reprise : numéros des contrats repris et nombre de contrats qui avaient déjà leurs taux. */
	public record Resultat(List<String> repris, int dejaRenseignes) {
	}

	/** Automatique : après la première reprise, rien n'est journalisé quand il n'y a rien à reprendre. */
	@Scheduled(initialDelayString = "${app.tarifs.reprise-demarrage-ms:0}",
			fixedDelayString = "${app.tarifs.reprise-ms:300000}")
	void automatique() {
		executer(false);
	}

	public Resultat executer() {
		return executer(true);
	}

	private Resultat executer(boolean journalToujours) {
		boolean premiere = taux.reprises().isEmpty();
		Set<String> renseignes = taux.contratsRenseignes();
		List<String> repris = new ArrayList<>();
		int deja = 0;
		for (ContratGestion c : contrats.findAllByOrderByIdAsc()) {
			if (!renseignes.contains(c.getNumeroContrat()) && reprendre(c)) {
				repris.add(c.getNumeroContrat());
			} else {
				deja++;
			}
		}
		if (journalToujours || premiere || !repris.isEmpty()) {
			taux.journaliserReprise(repris, deja);
			MDC.put("layer", "service");
			try {
				log.info("reprise des taux de frais : {} contrats repris, {} deja renseignes", repris.size(), deja);
			} finally {
				MDC.remove("layer");
			}
		}
		if (!premiere && !repris.isEmpty()) {
			alertes.signaler(ORIGINE_ALERTE, "Contrats trouvés sans taux de frais, repris : " + String.join(", ", repris));
		}
		return new Resultat(List.copyOf(repris), deja);
	}

	private boolean reprendre(ContratGestion contrat) {
		try {
			return taux.reprendre(contrat.getNumeroContrat(), contrat.getProduit(), contrat.getCreeLe());
		} catch (DataIntegrityViolationException dejaFait) {
			return false; // repris au même moment par un autre réplica
		}
	}

}
