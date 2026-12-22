package com.example.compteunique.catalogue;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;

/**
 * Délai affiché avant la validation d'un arbitrage (CU-339, CU-319) ou d'un rachat (CU-340), décisions PO du
 * 22/12/2026 : celui du produit, ou celui de la valeur liquidative la moins fréquente quand elle n'est pas quotidienne.
 */
public final class DelaiExecution {

	public static final String DELAI_VL = "selon la prochaine valeur liquidative (%s)";

	private static final Map<Produit, String> DELAIS = Map.of(Produit.AV, "sous 3 jours ouvrés", Produit.PER,
			"sous 3 à 6 jours ouvrés");
	/** Du plus fréquent au moins fréquent. */
	private static final List<String> RYTHMES_NON_QUOTIDIENS = List.of("hebdomadaire", "bimensuelle", "mensuelle");

	private DelaiExecution() {
	}

	public static String delai(Produit produit, Optional<String> rythme) {
		return rythme.map(r -> String.format(DELAI_VL, r)).orElse(DELAIS.get(produit));
	}

	/** Rythme non quotidien le moins fréquent de ces supports (un support retiré garde sa périodicité) ; vide sinon. */
	public static Optional<String> rythme(CatalogueService catalogue, Collection<String> supports) {
		return supports.stream().filter(code -> !FondsEuros.est(code))
				.map(code -> catalogue.support(code).map(SupportUc::periodiciteVl).orElse(""))
				.map(p -> p.strip().toLowerCase(Locale.ROOT)).filter(RYTHMES_NON_QUOTIDIENS::contains)
				.max(Comparator.comparingInt(RYTHMES_NON_QUOTIDIENS::indexOf));
	}

}
