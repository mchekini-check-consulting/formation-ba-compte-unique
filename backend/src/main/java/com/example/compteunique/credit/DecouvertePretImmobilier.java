package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.credit.SimulateurImmobilier.Garantie;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.Loggable;

/**
 * CU-599 (IMMO-01) : contenu de la page « Découvrir le prêt immobilier » et de son PDF. L'exemple est calculé avec les
 * barèmes en vigueur, comme le simulateur ; barème périmé : pas d'exemple, et la même alerte que le simulateur (une seule).
 */
@Service
@Loggable
public class DecouvertePretImmobilier {

	static final BigDecimal MONTANT = new BigDecimal("200000");
	static final int DUREE_ANS = 20;

	private final Baremes baremes;
	private final SimulateurImmobilier simulateur;
	private final Fonctionnalites fonctionnalites;
	private final DateMetier dateMetier;

	public DecouvertePretImmobilier(Baremes baremes, SimulateurImmobilier simulateur, Fonctionnalites fonctionnalites,
			DateMetier dateMetier) {
		this.baremes = baremes;
		this.simulateur = simulateur;
		this.fonctionnalites = fonctionnalites;
		this.dateMetier = dateMetier;
	}

	/** etapes : liste numérotée, vide pour les autres parties. */
	public record Partie(String titre, List<String> paragraphes, List<String> etapes) {
	}

	/** Un des 12 points de l'article R313-3 du Code de la consommation. */
	public record Information(String titre, List<String> paragraphes) {
	}

	/** Prêt avec une caution, calculé avec les barèmes du jour. */
	public record Exemple(BigDecimal montant, int dureeAns, int mensualites, BigDecimal mensualite, BigDecimal taegPct,
			BigDecimal coutTotal, BigDecimal totalDu) {
	}

	/**
	 * avertissement : vide en preprod et prod ; exemple : vide si un barème est absent ou périmé. creeLe : date métier, celle
	 * des taux de l'exemple, reprise dans le PDF.
	 */
	public record Contenu(String version, LocalDate versionDu, LocalDate creeLe, String avertissement, List<Partie> parties, Exemple exemple,
			String exempleIndisponible, List<Information> informations, String engagement) {
	}

	@Transactional
	public Contenu contenu() {
		simulateur.exigerActive();
		Exemple exemple = baremes.trouver(PretImmobilier.TYPES, Baremes.SIMULATEUR_INDISPONIBLE)
				.map(DecouvertePretImmobilier::exemple).orElse(null);
		boolean environnementDeTest = Boolean.TRUE.equals(fonctionnalites.etats().get("outils-test"));
		return new Contenu(DecouvertePretTexte.VERSION, DecouvertePretTexte.VERSION_DU, dateMetier.aujourdhui(),
				environnementDeTest ? DecouvertePretTexte.AVERTISSEMENT : null,
				DecouvertePretTexte.PARTIES, exemple, exemple == null ? DecouvertePretTexte.EXEMPLE_INDISPONIBLE : null,
				DecouvertePretTexte.informations(exemple), DecouvertePretTexte.ENGAGEMENT);
	}

	private static Exemple exemple(Map<TypeBareme, BigDecimal> valeurs) {
		var calcul = new PretImmobilier(valeurs, Garantie.CAUTION, false).calculer(MONTANT, DUREE_ANS).calcul();
		return new Exemple(MONTANT, DUREE_ANS, DUREE_ANS * 12, calcul.mensualite(), calcul.taegPct(), calcul.coutTotal(),
				MONTANT.add(calcul.coutTotal()));
	}

}
