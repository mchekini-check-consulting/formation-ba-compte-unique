package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.evenements.MessageEvenement;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.registre.MouvementRegistre.Operation;
import com.example.compteunique.registre.MouvementRegistre.Sens;
import com.example.compteunique.registre.MouvementRegistre.Type;

/**
 * CU-378 (TECH-10) : lit les ordres exécutés sous le groupe cu-epargne-&lt;environnement&gt;-registre. Un mouvement par
 * « ordre exécuté » ; « exécution du jour terminée » déclenche l'instantané. Un événement reçu deux fois ne produit
 * qu'un seul effet. Les deux n'ont pas la même clé : ils peuvent arriver dans n'importe quel ordre.
 */
@Service
@Loggable
public class LectureOrdresExecutes {

	static final String MODULE = "registre";

	private final Registre registre;
	private final Evenements evenements;
	private final ConfigurationKafka configuration;

	public LectureOrdresExecutes(Registre registre, Evenements evenements, ConfigurationKafka configuration) {
		this.registre = registre;
		this.evenements = evenements;
		this.configuration = configuration;
	}

	@KafkaListener(id = "registre-ordres-executes", topics = "#{@configurationKafka.nomDe('ORDRES_EXECUTES')}",
			groupId = "#{@configurationKafka.groupe('" + MODULE + "')}")
	@Transactional
	public void recevoir(ConsumerRecord<String, String> message) {
		MessageEvenement evenement = MessageEvenement.lire(message.value());
		if (!evenements.premiereFois(configuration.groupe(MODULE), evenement.id())) {
			return;
		}
		Map<String, Object> contenu = evenement.contenu();
		switch (evenement.type()) {
			case "OrdreExecute" -> registre.enregistrerOrdreExecute(evenement.id(), evenement.date(), operation(contenu));
			case "ExecutionDuJourTerminee" -> registre.executionTerminee(evenement.date(),
					((Number) contenu.get("ordresExecutes")).intValue());
			default -> {
				// « ordre rejeté » : aucun mouvement.
			}
		}
	}

	private static Operation operation(Map<String, Object> contenu) {
		return new Operation(texte(contenu, "numeroContrat"), texte(contenu, "support"),
				Type.valueOf(texte(contenu, "type")), Sens.valueOf(texte(contenu, "sens")),
				nombre(contenu, "nombreParts"), nombre(contenu, "valeurLiquidative"),
				new BigDecimal(texte(contenu, "montant")), LocalDate.parse(texte(contenu, "dateValeur")));
	}

	private static String texte(Map<String, Object> contenu, String cle) {
		Object valeur = contenu.get(cle);
		if (valeur == null) {
			throw new IllegalArgumentException("ordre exécuté incomplet : " + cle);
		}
		return valeur.toString();
	}

	private static BigDecimal nombre(Map<String, Object> contenu, String cle) {
		return contenu.get(cle) == null ? null : new BigDecimal(contenu.get(cle).toString());
	}

}
