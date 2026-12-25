package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * CU-606 : assureur de la banque. Il pose lui-même ses questions de santé à la cliente : l'application ne reçoit que sa
 * décision. Sans assureur déclaré dans l'application, une demande reste « à envoyer ».
 */
public interface Assureur {

	enum Decision {
		ACCEPTEE, AVEC_CONDITIONS, REFUSEE, EN_ATTENTE, INDISPONIBLE
	}

	/** nouveauTarifPct : prix par an sur le montant emprunté, seulement avec des conditions. */
	record Reponse(Decision decision, BigDecimal nouveauTarifPct) {
	}

	/** numero : celui de la demande, repris dans une réponse envoyée plus tard. */
	Reponse demander(UUID cliente, long numero);

}
