package com.example.compteunique.execution;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.logging.Loggable;

/**
 * Suivi du contrat (PO 04/12/2026, « Versé le … · investi le … ») : ordre d'origine de chaque événement « ordre
 * exécuté », pour retrouver la date d'encaissement d'un versement investi (lecture seule).
 */
@Service
@Loggable
public class OrdresExecutes {

	private final ExecutionOrdreRepository executions;

	public OrdresExecutes(ExecutionOrdreRepository executions) {
		this.executions = executions;
	}

	/** Événement « ordre exécuté » → ordre ; un événement inconnu (reprise de test) est absent de la réponse. */
	@Transactional(readOnly = true)
	public Map<UUID, UUID> ordresDesEvenements(Collection<UUID> evenements) {
		if (evenements.isEmpty()) {
			return Map.of();
		}
		return executions.findByEvenementIdIn(evenements).stream()
				.collect(Collectors.toMap(ExecutionOrdre::getEvenementId, ExecutionOrdre::getOrdreId, (a, b) -> a));
	}

}
