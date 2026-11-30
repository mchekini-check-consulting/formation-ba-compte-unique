package com.example.compteunique.execution;

import java.time.LocalDate;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.evenements.MessageEvenement;
import com.example.compteunique.logging.Loggable;

/**
 * CU-377 (TECH-09) : démarre l'exécution des ordres à la réception de « catalogue mis à jour » (TECH-13), sous le groupe
 * cu-epargne-&lt;environnement&gt;-execution. Seul l'événement de la date métier du jour compte : les anciens, relus au
 * premier démarrage, sont ignorés. Reçu une seconde fois pour la même date, il n'exécute rien de plus.
 */
@Service
@Loggable
public class DemarrageExecution {

	static final String MODULE = "execution";
	static final String CATALOGUE_MIS_A_JOUR = "CatalogueMisAJour";

	private static final Logger log = LoggerFactory.getLogger(DemarrageExecution.class);

	private final ExecutionDesOrdres execution;
	private final Evenements evenements;
	private final ConfigurationKafka configuration;
	private final DateMetier dateMetier;
	private final ExecutionDuJourRepository jours;
	private final AlertesEquipe alertes;
	private final boolean active;

	DemarrageExecution(ExecutionDesOrdres execution, Evenements evenements, ConfigurationKafka configuration,
			DateMetier dateMetier, ExecutionDuJourRepository jours, AlertesEquipe alertes,
			@Value("${app.execution.active:true}") boolean active) {
		this.execution = execution;
		this.evenements = evenements;
		this.configuration = configuration;
		this.dateMetier = dateMetier;
		this.jours = jours;
		this.alertes = alertes;
		this.active = active;
	}

	@KafkaListener(id = "execution-ordres", topics = "#{@configurationKafka.nomDe('CATALOGUE')}",
			groupId = "#{@configurationKafka.groupe('" + MODULE + "')}")
	@Transactional
	public void recevoir(ConsumerRecord<String, String> message) {
		MessageEvenement evenement = MessageEvenement.lire(message.value());
		if (!CATALOGUE_MIS_A_JOUR.equals(evenement.type())
				|| !evenements.premiereFois(configuration.groupe(MODULE), evenement.id())) {
			return;
		}
		if (!active) {
			// Décision PO du 30/11/2026 : chaîne suspendue (EXECUTION_ACTIVE=false) jusqu'au premier lancement autorisé.
			return;
		}
		LocalDate attendue = dateMetier.aujourdhui();
		if (!evenement.date().equals(attendue)) {
			MDC.put("layer", "service");
			try {
				log.warn("catalogue mis a jour ignore : sa date n'est pas la date metier du jour");
			} finally {
				MDC.remove("layer");
			}
			// Décision PO du 30/11/2026 : alerte (date attendue, date reçue) pour relancer la chaîne. Pas d'alerte pour les
			// anciens événements relus au premier démarrage (aucune exécution encore), ni pour un jour déjà exécuté.
			if (jours.count() > 0 && jours.findByDateMetier(evenement.date()).isEmpty()) {
				alertes.signaler(ExecutionDesOrdres.ORIGINE_ALERTE,
						"« Catalogue mis à jour » ignoré : date attendue " + attendue + ", date reçue " + evenement.date()
								+ ". Les ordres attendent la prochaine nuit ; relancer la chaîne si besoin.");
			}
			return;
		}
		execution.executer(evenement.date(), evenement.id());
	}

}
