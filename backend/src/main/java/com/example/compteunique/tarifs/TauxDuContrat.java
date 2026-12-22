package com.example.compteunique.tarifs;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.tarifs.TauxContrat.Origine;

/**
 * CU-529 (CTR-01) : taux de frais du contrat, fonction publique du module Tarifs (ADR-001, règle 1). Les calculs de frais
 * (mandat ; plus tard PER-24, AV-16, PER-09, AV-09) lisent ces taux, jamais ceux du produit : un contrat sans taux
 * enregistrés est une erreur ({@link TauxNonEnregistres}).
 */
@Service
@Loggable
public class TauxDuContrat {

	private final TauxContratRepository taux;
	private final ParametresTarifaires produits;
	private final JournalRepriseRepository reprises;
	private final DateMetier dateMetier;

	public TauxDuContrat(TauxContratRepository taux, ParametresTarifaires produits, JournalRepriseRepository reprises,
			DateMetier dateMetier) {
		this.taux = taux;
		this.produits = produits;
		this.reprises = reprises;
		this.dateMetier = dateMetier;
	}

	/** À la création du contrat : copie les taux du produit en vigueur à ce moment. */
	@Transactional
	public void enregistrer(String numeroContrat, Produit produit, OffsetDateTime creeLe) {
		copier(numeroContrat, produit, creeLe, Origine.SOUSCRIPTION);
	}

	/**
	 * CU-539 : frais affichés au récapitulatif avant signature, lus dans les conditions en vigueur maintenant, celles
	 * qu'une souscription signée maintenant copierait dans le contrat : unités de compte, fonds en euros seulement s'il
	 * est renseigné, surcoût de gestion pilotée. CU-528 : seulement les types de frais du mode de gestion choisi.
	 */
	@Transactional(readOnly = true)
	public List<FraisAffiche> fraisASouscrire(Produit produit, List<TypeFrais> types) {
		VersionTarifaire conditions = produits.enVigueur(produit, dateMetier.maintenant().toOffsetDateTime());
		return types.stream()
				.filter(t -> conditions.taux(t) != null).map(t -> new FraisAffiche(t, conditions.taux(t))).toList();
	}

	/**
	 * CU-539 (PO 03/12/2026) : version des conditions qu'une souscription signée maintenant copierait dans le contrat ;
	 * montrée au récapitulatif, comparée à la signature (la cliente ne signe jamais un taux qu'elle n'a pas vu).
	 */
	@Transactional(readOnly = true)
	public String versionASouscrire(Produit produit) {
		return produits.enVigueur(produit, dateMetier.maintenant().toOffsetDateTime()).getVersion();
	}

	/** Un taux de frais, en %. */
	public record FraisAffiche(TypeFrais type, BigDecimal tauxPct) {
	}

	/** Reprise d'un contrat sans taux : ceux en vigueur à sa création ; false si le contrat en a déjà (rien ne change). */
	@Transactional
	public boolean reprendre(String numeroContrat, Produit produit, OffsetDateTime creeLe) {
		if (taux.existsByNumeroContrat(numeroContrat)) {
			return false;
		}
		copier(numeroContrat, produit, creeLe, Origine.REPRISE);
		return true;
	}

	private void copier(String numeroContrat, Produit produit, OffsetDateTime creeLe, Origine origine) {
		VersionTarifaire conditions = produits.enVigueur(produit, creeLe);
		LocalDate dateEffet = DateMetier.heureDeParis(creeLe).toLocalDate();
		OffsetDateTime maintenant = dateMetier.maintenant().toOffsetDateTime();
		taux.saveAllAndFlush(Arrays.stream(TypeFrais.values())
				.map(t -> new TauxContrat(numeroContrat, t, conditions, dateEffet, origine, maintenant)).toList());
	}

	/** Taux du contrat en % ; vide : non renseigné (jamais 0). */
	@Transactional(readOnly = true)
	public Optional<BigDecimal> taux(String numeroContrat, TypeFrais type) {
		TauxContrat ligne = taux.findByNumeroContratAndTypeFrais(numeroContrat, type)
				.orElseThrow(TauxNonEnregistres::new);
		return Optional.ofNullable(ligne.getTauxPct());
	}

	/** Les taux du contrat, avec la version des conditions et la date d'effet. */
	@Transactional(readOnly = true)
	public List<TauxContrat> lire(String numeroContrat) {
		List<TauxContrat> lignes = taux.findByNumeroContratOrderById(numeroContrat == null ? "" : numeroContrat.strip());
		if (lignes.isEmpty()) {
			throw new TauxNonEnregistres();
		}
		return lignes;
	}

	@Transactional(readOnly = true)
	public Set<String> contratsRenseignes() {
		return taux.contratsRenseignes();
	}

	@Transactional
	public void journaliserReprise(List<String> repris, int dejaRenseignes) {
		reprises.save(new JournalReprise(dateMetier.maintenant().toOffsetDateTime(), repris.size(), dejaRenseignes,
				String.join(", ", repris)));
	}

	@Transactional(readOnly = true)
	public List<JournalReprise> reprises() {
		return reprises.findTop20ByOrderByIdDesc();
	}

	/** Contrat inconnu ou sans taux enregistrés (404). */
	public static class TauxNonEnregistres extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public TauxNonEnregistres() {
			super("Aucun taux de frais enregistré pour ce contrat.");
		}

	}

}
