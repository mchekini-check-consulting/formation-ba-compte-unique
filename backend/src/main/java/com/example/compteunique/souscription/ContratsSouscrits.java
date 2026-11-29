package com.example.compteunique.souscription;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.logging.Loggable;

/**
 * CU-378 (décision PO D10) : fonction publique du module Souscription (ADR-001, règle 1), séparée pour que le module
 * Ordres puisse l'appeler. Un contrat souscrit n'est pas un contrat de test : la purge de test ne touche pas à ses
 * mouvements réels.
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
