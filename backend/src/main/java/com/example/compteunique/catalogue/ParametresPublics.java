package com.example.compteunique.catalogue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.stereotype.Service;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TypeFrais;

/**
 * CU-24 (US-00) et D1 / D7 du PO (27/11/2026) : paramètres publics des produits, affichés par la page publique et
 * l'espace, fonction publique du module Catalogue (ADR-001). Une seule source : frais des unités de compte (CU-412),
 * fonds en euros de l'assurance vie et du PER (taux brut visé, date de mise à jour du taux, frais de gestion, taux
 * servi) et regroupement des catégories en familles (lot 6). Un paramètre vide vaut null (ou une liste vide) : l'écran
 * ne l'affiche pas, aucune valeur n'est inventée.
 */
@Service
public class ParametresPublics {

	/** Fonds en euros d'un produit ; chaque champ est null tant que son paramètre n'est pas renseigné. */
	public record FondsEuros(BigDecimal tauxBrutVisePct, LocalDate dateMiseAJour, BigDecimal fraisGestionPct,
			BigDecimal tauxServiPct) {

		/** CU-529 : frais de gestion lus dans les conditions tarifaires du produit (module Tarifs). */
		FondsEuros avecFrais(BigDecimal frais) {
			return new FondsEuros(tauxBrutVisePct, dateMiseAJour, frais, tauxServiPct);
		}

	}

	/** Seuls champs exposés sans connexion (aucune donnée de cliente). */
	public record Vue(Map<Produit, BigDecimal> fraisUcPct, FondsEuros fondsEurosAv, FondsEuros fondsEurosPer,
			Map<String, String> famillesCategories, Map<Produit, BigDecimal> fraisEntreePct,
			Map<String, String> mentions, Map<String, String> infoBulles) {
	}

	/** Lot 7 : mentions réglementaires (app.mentions.*, variables MENTION_* de helm.yaml). */
	/** Lot 7 (PO, 29/11/2026) : info-bulles d'une phrase (app.infobulles.*, variables INFOBULLE_* de helm.yaml). */
	static final List<String> INFO_BULLES = List.of("unite-de-compte", "valeur-liquidative", "niveau-risque", "non-cote",
			"fonds-euros", "gestion-pilotee", "gestion-libre", "plafond-retraite");

	static final List<String> MENTIONS = List.of("taux-non-garanti", "capital-garanti-fonds-euros",
			"etiquette-fonds-euros", "perte-capital-uc", "performances-passees", "non-cote", "interets-fonds-euros",
			"gains-per", "estimation-non-contractuelle", "epargne-bloquee-per");

	private final SupportsEligibles eligibles;
	private final ParametresTarifaires tarifs;
	private final FondsEuros fondsEurosAv;
	private final FondsEuros fondsEurosPer;
	private final Map<String, String> familles;
	private final Map<Produit, BigDecimal> fraisEntree = new EnumMap<>(Produit.class);
	private final Map<String, String> mentionsRenseignees = new LinkedHashMap<>();
	private final Map<String, String> infoBulles = new LinkedHashMap<>();

	@Autowired
	public ParametresPublics(SupportsEligibles eligibles, ParametresTarifaires tarifs,
			@Value("${app.catalogue.fonds-euros-av.taux-brut-vise:}") String tauxBrutVise,
			@Value("${app.catalogue.fonds-euros-av.date-mise-a-jour:}") String dateMiseAJour,
			@Value("${app.catalogue.fonds-euros-av.taux-servi:}") String tauxServi,
			@Value("${app.catalogue.fonds-euros-per.taux-brut-vise:}") String tauxBrutVisePer,
			@Value("${app.catalogue.fonds-euros-per.date-mise-a-jour:}") String dateMiseAJourPer,
			@Value("${app.catalogue.fonds-euros-per.taux-servi:}") String tauxServiPer,
			@Value("${app.catalogue.familles:}") String familles, Environment configuration) {
		this.eligibles = eligibles;
		this.tarifs = tarifs;
		this.fondsEurosAv = fonds(tauxBrutVise, dateMiseAJour, tauxServi);
		this.fondsEurosPer = fonds(tauxBrutVisePer, dateMiseAJourPer, tauxServiPer);
		this.familles = familles(familles);
		this.fraisEntree.put(Produit.PER, nombre(configuration.getProperty("app.catalogue.frais-entree.per", "")));
		this.fraisEntree.put(Produit.AV, nombre(configuration.getProperty("app.catalogue.frais-entree.av", "")));
		for (String cle : MENTIONS) {
			String texte = configuration.getProperty("app.mentions." + cle, "").strip();
			if (!texte.isEmpty()) {
				this.mentionsRenseignees.put(cle, texte);
			}
		}
		for (String cle : INFO_BULLES) {
			String texte = configuration.getProperty("app.infobulles." + cle, "").strip();
			if (!texte.isEmpty()) {
				this.infoBulles.put(cle, texte);
			}
		}
	}

	/** Fonds en euros de l'assurance vie seul (les autres paramètres vides). */
	ParametresPublics(SupportsEligibles eligibles, ParametresTarifaires tarifs, String tauxBrutVise,
			String dateMiseAJour) {
		this(eligibles, tarifs, tauxBrutVise, dateMiseAJour, "", "", "", "", "", new StandardEnvironment());
	}

	public Vue lire() {
		Map<Produit, BigDecimal> frais = new EnumMap<>(Produit.class);
		for (Produit p : Produit.values()) {
			frais.put(p, eligibles.fraisContrat(p));
		}
		return new Vue(frais, fondsEurosAv.avecFrais(tarifs.taux(Produit.AV, TypeFrais.FONDS_EUROS)),
				fondsEurosPer.avecFrais(tarifs.taux(Produit.PER, TypeFrais.FONDS_EUROS)), familles, Collections.unmodifiableMap(fraisEntree),
				Collections.unmodifiableMap(mentionsRenseignees), Collections.unmodifiableMap(infoBulles));
	}

	private static FondsEuros fonds(String tauxBrutVise, String date, String tauxServi) {
		return new FondsEuros(nombre(tauxBrutVise), date.isBlank() ? null : LocalDate.parse(date.strip()),
				null, nombre(tauxServi));
	}

	/** « SCPI:Immobilier;OPCVM actions:Actions » → {SCPI=Immobilier, OPCVM actions=Actions} ; vide → {}. */
	static Map<String, String> familles(String valeur) {
		Map<String, String> familles = new LinkedHashMap<>();
		for (String paire : valeur.split(";")) {
			int separateur = paire.lastIndexOf(':');
			if (separateur > 0 && separateur < paire.length() - 1) {
				familles.put(paire.substring(0, separateur).strip(), paire.substring(separateur + 1).strip());
			}
		}
		return Map.copyOf(familles);
	}

	private static BigDecimal nombre(String valeur) {
		return valeur.isBlank() ? null : new BigDecimal(valeur.strip());
	}

}
