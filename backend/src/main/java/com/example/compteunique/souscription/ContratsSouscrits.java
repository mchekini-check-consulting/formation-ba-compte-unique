package com.example.compteunique.souscription;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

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

	/** Premier versement d'un contrat souscrit : son identifiant et le montant débité à la signature. */
	public record PremierVersement(UUID id, BigDecimal montant) {
	}

	/** Identifiant du premier versement, calculé à la signature (compte courant débité) à partir du numéro de contrat. */
	static UUID idPremierVersement(String numeroContrat) {
		return UUID.nameUUIDFromBytes(("souscription:" + numeroContrat).getBytes(StandardCharsets.UTF_8));
	}

	/** Premier versement du contrat ; vide s'il ne vient pas d'une souscription signée. */
	@Transactional(readOnly = true)
	public Optional<PremierVersement> premierVersement(String numeroContrat) {
		return souscriptions.findByNumeroContrat(numeroContrat)
				.map(s -> new PremierVersement(idPremierVersement(numeroContrat), s.getMontant()));
	}

	/** Vrai si ce contrat vient d'une souscription signée par une cliente. */
	@Transactional(readOnly = true)
	public boolean estSouscrit(String numeroContrat) {
		return souscriptions.existsByNumeroContrat(numeroContrat);
	}

}
