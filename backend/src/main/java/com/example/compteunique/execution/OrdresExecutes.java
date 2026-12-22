package com.example.compteunique.execution;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.function.BinaryOperator;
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

	/**
	 * AV-08 / PER-12 (suivi des arbitrages) : date de valeur de chaque ordre exécuté, la plus récente de ses exécutions
	 * (l'achat d'un arbitrage entre deux UC suit la vente) ; un ordre pas encore exécuté est absent de la réponse.
	 */
	@Transactional(readOnly = true)
	public Map<UUID, LocalDate> datesDeValeur(Collection<UUID> ordres) {
		if (ordres.isEmpty()) {
			return Map.of();
		}
		return executions.findByOrdreIdIn(ordres).stream().collect(Collectors.toMap(ExecutionOrdre::getOrdreId,
				ExecutionOrdre::getDateValeur, BinaryOperator.maxBy(Comparator.naturalOrder())));
	}

}
