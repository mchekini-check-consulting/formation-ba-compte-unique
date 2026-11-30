package com.example.compteunique.tarifs;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-529 (CTR-01) : taux de frais des produits, fonction publique du module Tarifs (ADR-001, règle 1). Ils sont affichés
 * avant la souscription et copiés dans chaque nouveau contrat ({@link TauxDuContrat}) ; un contrat signé ne les lit plus.
 * Un changement de taux crée une nouvelle version, datée selon la date métier ; les versions passées sont conservées.
 */
@Service
@Loggable
public class ParametresTarifaires {

	static final String PAGE = "/test/parametres";

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final int DECIMALES = 2;

	private final VersionTarifaireRepository versions;
	private final DateMetier dateMetier;
	private final JournalRecette journal;

	public ParametresTarifaires(VersionTarifaireRepository versions, DateMetier dateMetier, JournalRecette journal) {
		this.versions = versions;
		this.dateMetier = dateMetier;
		this.journal = journal;
	}

	/** Conditions tarifaires en vigueur à la date métier. */
	@Transactional(readOnly = true)
	public VersionTarifaire enVigueur(Produit produit) {
		return enVigueur(produit, maintenant());
	}

	/** Conditions en vigueur à un moment donné ; avant la version initiale : la version initiale (PO, 30/11/2026). */
	@Transactional(readOnly = true)
	public VersionTarifaire enVigueur(Produit produit, OffsetDateTime le) {
		List<VersionTarifaire> toutes = versions(produit);
		return toutes.stream().filter(v -> !v.getEnVigueurDepuis().isAfter(le)).findFirst().orElseGet(toutes::getLast);
	}

	/** Taux du produit en % pour une nouvelle souscription ; null : non renseigné. */
	@Transactional(readOnly = true)
	public BigDecimal taux(Produit produit, TypeFrais type) {
		return enVigueur(produit).taux(type);
	}

	/** Outil de recette (local, dev et qualif) : nouveau taux, pour les nouvelles souscriptions seulement. */
	@Transactional
	public VersionTarifaire modifier(Produit produit, TypeFrais type, BigDecimal tauxPct) {
		if (tauxPct == null || tauxPct.signum() < 0 || tauxPct.compareTo(CENT) > 0 || tauxPct.scale() > DECIMALES) {
			throw new TauxInvalide();
		}
		VersionTarifaire actuelle = enVigueur(produit);
		Map<TypeFrais, BigDecimal> taux = taux(actuelle);
		taux.put(type, tauxPct.setScale(DECIMALES));
		return remplacer(actuelle, taux);
	}

	/** Outil de recette : les taux reprennent ceux de la version initiale. */
	@Transactional
	public VersionTarifaire revenirAuxTauxInitiaux(Produit produit) {
		return remplacer(enVigueur(produit), taux(versions(produit).getLast()));
	}

	/** Nouvelle version si un taux change ; sinon la version actuelle reste en vigueur. */
	private VersionTarifaire remplacer(VersionTarifaire actuelle, Map<TypeFrais, BigDecimal> taux) {
		List<TypeFrais> changes = Arrays.stream(TypeFrais.values()).filter(t -> !egaux(actuelle.taux(t), taux.get(t)))
				.toList();
		if (changes.isEmpty()) {
			return actuelle;
		}
		VersionTarifaire nouvelle = nouvelle(actuelle.getProduit());
		for (TypeFrais t : TypeFrais.values()) {
			nouvelle.avec(t, taux.get(t));
		}
		for (TypeFrais t : changes) {
			journal.enregistrer(PAGE, "Taux " + actuelle.getProduit() + ", " + t, texte(actuelle, t),
					texte(nouvelle, t));
		}
		return versions.saveAndFlush(nouvelle);
	}

	/** Format validé par le PO (30/11/2026) : AV-2026-12-04, puis AV-2026-12-04-2 le même jour. */
	private VersionTarifaire nouvelle(Produit produit) {
		LocalDate jour = dateMetier.aujourdhui();
		String nom = produit.name() + "-" + jour;
		long memeJour = versions(produit).stream().filter(v -> v.getDateEffet().equals(jour)).count();
		return new VersionTarifaire(produit, memeJour == 0 ? nom : nom + "-" + (memeJour + 1), jour, maintenant());
	}

	/** Versions du produit, de la plus récente à la plus ancienne. */
	private List<VersionTarifaire> versions(Produit produit) {
		List<VersionTarifaire> toutes = versions.findByProduitOrderByEnVigueurDepuisDescIdDesc(produit);
		if (toutes.isEmpty()) {
			throw new IllegalStateException("Aucune condition tarifaire pour " + produit);
		}
		return toutes;
	}

	private static Map<TypeFrais, BigDecimal> taux(VersionTarifaire v) {
		Map<TypeFrais, BigDecimal> taux = new EnumMap<>(TypeFrais.class);
		for (TypeFrais t : TypeFrais.values()) {
			taux.put(t, v.taux(t));
		}
		return taux;
	}

	private static String texte(VersionTarifaire v, TypeFrais type) {
		BigDecimal taux = v.taux(type);
		return (taux == null ? "non renseigné" : taux + " %") + " (" + v.getVersion() + ")";
	}

	private static boolean egaux(BigDecimal a, BigDecimal b) {
		return a == null ? b == null : b != null && a.compareTo(b) == 0;
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	/** Taux saisi hors limites (400). */
	public static class TauxInvalide extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public TauxInvalide() {
			super("Le taux doit être un pourcentage entre 0 et 100 (deux décimales).");
		}

	}

}
