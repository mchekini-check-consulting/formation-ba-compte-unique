package com.example.compteunique.souscription;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.clausedeces.Clause;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.VersementSigne;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService;

/**
 * CU-377 / CU-378 (décisions PO D10 et D11) : fonction publique du module Souscription (ADR-001, règle 1), séparée pour
 * que le module Ordres puisse l'appeler. Un contrat souscrit n'est jamais un contrat de test : ni ses ordres ni ses
 * mouvements réels ne sont touchés par la remise à zéro de test.
 */
@Service
@Loggable
public class ContratsSouscrits {

	/** Nombre maximal de lignes d'un versement (une par support du catalogue ; une centaine de supports). */
	private static final int LIGNES_MAX = 1000;

	private final SouscriptionRepository souscriptions;
	private final BeneficiaireClauseRepository beneficiaires;

	public ContratsSouscrits(SouscriptionRepository souscriptions, BeneficiaireClauseRepository beneficiaires) {
		this.souscriptions = souscriptions;
		this.beneficiaires = beneficiaires;
	}

	/** Clause bénéficiaire choisie à la souscription, en vigueur depuis la signature du contrat. */
	public record ClauseInitiale(Clause clause, OffsetDateTime signeeLe) {
	}

	/** CU-343 / CU-620 : clause initiale du contrat ; vide s'il ne vient pas d'une souscription signée. */
	@Transactional(readOnly = true)
	public Optional<ClauseInitiale> clauseInitiale(String numeroContrat) {
		return souscriptions.findByNumeroContrat(numeroContrat).map(s -> new ClauseInitiale(
				s.clause(beneficiaires.findBySouscriptionIdOrderByRang(s.getId())), s.getSigneeLe()));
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

	/**
	 * Décision PO V9 du 02/12/2026 : vrai si cet ordre fait partie du premier versement du contrat, débité du compte
	 * courant à la signature (les identifiants des ordres sont calculés à partir de celui du versement).
	 */
	@Transactional(readOnly = true)
	public boolean estDuPremierVersement(String numeroContrat, UUID ordreId) {
		return premierVersement(numeroContrat).map(PremierVersement::id)
				.map(id -> IntStream.range(0, LIGNES_MAX).anyMatch(i -> OrdresService.idOrdre(id, i).equals(ordreId)))
				.orElse(false);
	}

	/**
	 * Suivi (PO 03/12/2026, « Versé le … ») : date d'encaissement du premier versement (débit du compte courant à la
	 * signature de la souscription), si cet ordre en fait partie ; vide sinon.
	 */
	@Transactional(readOnly = true)
	public Optional<LocalDate> encaissementDuPremierVersement(String numeroContrat, UUID ordreId) {
		return souscriptions.findByNumeroContrat(numeroContrat).filter(s -> s.getSigneeLe() != null)
				.filter(s -> estDuPremierVersement(numeroContrat, ordreId))
				.map(s -> DateMetier.heureDeParis(s.getSigneeLe()).toLocalDate());
	}

	/** CU-564 : premiers versements PER signés, encaissés le jour de la signature (heure de Paris). */
	@Transactional(readOnly = true)
	public List<VersementSigne> premiersVersementsPer() {
		return souscriptions.findByProduitAndSigneeLeNotNull(Produit.PER).stream()
				.map(s -> new VersementSigne(s.getCustomerId(), Origine.SOUSCRIPTION, s.getId().toString(),
						s.getNumeroContrat(), s.getMontant(), DateMetier.heureDeParis(s.getSigneeLe()).toLocalDate(),
						s.getSigneeLe()))
				.toList();
	}

	/** Vrai si ce contrat vient d'une souscription signée par une cliente. */
	@Transactional(readOnly = true)
	public boolean estSouscrit(String numeroContrat) {
		return souscriptions.existsByNumeroContrat(numeroContrat);
	}

}
