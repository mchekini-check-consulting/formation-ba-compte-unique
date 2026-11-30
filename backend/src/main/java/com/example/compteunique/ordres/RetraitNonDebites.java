package com.example.compteunique.ordres;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.souscription.ContratsSouscrits;
import com.example.compteunique.souscription.ContratsSouscrits.PremierVersement;

/**
 * Décision PO du 30/11/2026, en local, dev et qualif seulement : retire d'un contrat souscrit les versements « demandé »
 * qui n'ont pas débité le compte courant. Les ordres débités sont reconnus à leur identifiant, calculé à la signature à
 * partir du numéro de contrat : aucune supposition sur les dates ou les montants. Refusé si leur total n'est pas
 * exactement le montant débité à la signature.
 */
@Service
@Loggable
public class RetraitNonDebites {

	/** Nombre maximal de lignes d'un versement (une par support du catalogue ; une centaine de supports). */
	private static final int LIGNES_MAX = 1000;

	/** Ordres gardés et retirés d'un contrat, avec leurs montants ; cohérent : gardés = montant de la souscription. */
	public record Detail(String numeroContrat, BigDecimal montantSouscription, int gardes, BigDecimal montantGarde,
			int retires, BigDecimal montantRetire, int autres, boolean coherent) {
	}

	private final OrdreRepository ordres;
	private final JournalRetraitRepository journal;
	private final ContratsSouscrits contratsSouscrits;
	private final PositionsContrat positions;
	private final DateMetier dateMetier;

	RetraitNonDebites(OrdreRepository ordres, JournalRetraitRepository journal, ContratsSouscrits contratsSouscrits,
			PositionsContrat positions, DateMetier dateMetier) {
		this.ordres = ordres;
		this.journal = journal;
		this.contratsSouscrits = contratsSouscrits;
		this.positions = positions;
		this.dateMetier = dateMetier;
	}

	/** Ce qui serait gardé et retiré ; rien n'est supprimé. */
	@Transactional(readOnly = true)
	public Detail apercu(String numeroContrat) {
		return calculer(numeroContrat).detail();
	}

	/** Retire les versements non débités et journalise le retrait. */
	@Transactional
	public Detail retirer(String numeroContrat) {
		Calcul calcul = calculer(numeroContrat);
		if (!calcul.detail().coherent()) {
			throw new RetraitRefuse("Les ordres gardés ne font pas le montant débité à la signature : rien n'est retiré.");
		}
		if (!calcul.aRetirer().isEmpty()) {
			ordres.deleteAllInBatch(calcul.aRetirer());
			journal.save(new JournalRetrait(calcul.detail(), dateMetier.maintenant().toOffsetDateTime()));
		}
		return calcul.detail();
	}

	/** Les 10 derniers retraits. */
	@Transactional(readOnly = true)
	List<JournalRetrait> journal() {
		return journal.findTop10ByOrderByIdDesc();
	}

	private record Calcul(Detail detail, List<Ordre> aRetirer) {
	}

	private Calcul calculer(String numeroContrat) {
		positions.verifierAutorise();
		String contrat = numeroContrat == null ? "" : numeroContrat.strip();
		PremierVersement versement = contratsSouscrits.premierVersement(contrat)
				.orElseThrow(() -> new RetraitRefuse("Ce contrat ne vient pas d'une souscription signée."));
		Set<UUID> debites = IntStream.range(0, LIGNES_MAX).mapToObj(i -> OrdresService.idOrdre(versement.id(), i))
				.collect(Collectors.toSet());
		ordres.verrouiller(contrat);
		List<Ordre> tous = ordres.findByNumeroContrat(contrat);
		List<Ordre> gardes = tous.stream().filter(o -> debites.contains(o.getId())).toList();
		List<Ordre> aRetirer = tous.stream().filter(o -> !debites.contains(o.getId())
				&& o.getType() == TypeOrdre.VERSEMENT && o.getStatut() == StatutOrdre.DEMANDE).toList();
		BigDecimal montantGarde = total(gardes);
		return new Calcul(new Detail(contrat, versement.montant(), gardes.size(), montantGarde, aRetirer.size(),
				total(aRetirer), tous.size() - gardes.size() - aRetirer.size(),
				montantGarde.compareTo(versement.montant()) == 0), aRetirer);
	}

	private static BigDecimal total(List<Ordre> ordres) {
		return ordres.stream().map(Ordre::getMontant).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
	}

	/** Retrait refusé (409), avec le message à afficher. */
	public static class RetraitRefuse extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public RetraitRefuse(String message) {
			super(message);
		}

	}

}
