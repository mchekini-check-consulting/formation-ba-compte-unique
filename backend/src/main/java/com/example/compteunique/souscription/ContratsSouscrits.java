package com.example.compteunique.souscription;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.logging.Loggable;

/**
 * CU-377 / CU-378 (décisions PO D10 et D11) : fonction publique du module Souscription (ADR-001, règle 1), séparée pour
 * que le module Ordres puisse l'appeler. Un contrat souscrit n'est jamais un contrat de test : ni ses ordres ni ses
 * mouvements réels ne sont touchés par la remise à zéro de test.
 */
@Service
@Loggable
public class ContratsSouscrits {

	private final SouscriptionRepository souscriptions;

	public ContratsSouscrits(SouscriptionRepository souscriptions) {
		this.souscriptions = souscriptions;
	}

	/** Vrai si ce contrat vient d'une souscription signée par une cliente. */
	@Transactional(readOnly = true)
	public boolean estSouscrit(String numeroContrat) {
		return souscriptions.existsByNumeroContrat(numeroContrat);
	}

}
