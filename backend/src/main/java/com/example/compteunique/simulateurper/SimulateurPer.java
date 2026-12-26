package com.example.compteunique.simulateurper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleUnaryOperator;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.ParametresPublics;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.BaremesImpot;
import com.example.compteunique.fiscalite.FiscalitePer;
import com.example.compteunique.fiscalite.Paliers;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.GrilleHorizonPer;
import com.example.compteunique.gestion.ParametresGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TypeFrais;

/**
 * CU-555 (PER-27), CU-556 (PER-28) et CU-557 (PER-29) : simulateur PER, ouvert sans connexion (landing page) et depuis
 * l'espace. Rien n'est enregistré : ni la saisie (revenus, plafonds) ni le résultat (BA, 17/12/2026). Toutes les valeurs
 * viennent des paramètres : hypothèses et limites du simulateur, fiscalité du PER, barème de l'impôt, taux et frais en
 * vigueur du PER, grille de la gestion pilotée du PER, mentions.
 * <ul>
 * <li>Profil = gestion pilotée : frais des unités de compte + surcoût de gestion pilotée, sécurisation progressive
 * selon la grille par horizon (part sécurisée = la plus grande entre la part en fonds en euros du profil et la part
 * minimale à faible risque du palier, simulée au rendement du fonds en euros). Sans profil = gestion libre.</li>
 * <li>Économie d'impôt : déduit × TMI (mode simple) ; impôt avant − impôt après avec le dernier barème connu et un
 * revenu constant (mode précis).</li>
 * </ul>
 */
@Service
@Loggable
public class SimulateurPer {

	static final String INTERRUPTEUR = "simulateur-per";
	static final String INDISPONIBLE = "Le simulateur PER sera bientôt disponible.";
	static final List<String> MENTIONS = List.of("estimation-non-contractuelle", "taux-non-garanti", "perte-capital-uc",
			"epargne-bloquee-per");

	private static final String VERSEMENT_INITIAL = "versementInitial";
	private static final BigDecimal CENT = new BigDecimal("100");
	private static final double POURCENT = 100;
	private static final int MOIS = 12;
	private static final int AGE_MAX = 120;
	private static final String ANS = " ans.";
	private static final int REPORTS_MAX_ANS = 10;
	private static final BigDecimal PARTS_MAX = new BigDecimal("20");

	public enum TypeSortie {
		CAPITAL, RENTE, MIXTE
	}

	private final Fonctionnalites fonctionnalites;
	private final ParametresSimulateurPer parametres;
	private final FiscalitePer fiscalite;
	private final BaremesImpot baremes;
	private final ParametresTarifaires tarifs;
	private final ParametresGestion gestion;
	private final ParametresPublics publics;
	private final DateMetier dateMetier;

	public SimulateurPer(Fonctionnalites fonctionnalites, ParametresSimulateurPer parametres, FiscalitePer fiscalite,
			BaremesImpot baremes, ParametresTarifaires tarifs, ParametresGestion gestion, ParametresPublics publics,
			DateMetier dateMetier) {
		this.fonctionnalites = fonctionnalites;
		this.parametres = parametres;
		this.fiscalite = fiscalite;
		this.baremes = baremes;
		this.tarifs = tarifs;
		this.gestion = gestion;
		this.publics = publics;
		this.dateMetier = dateMetier;
	}

	/** Plafond reporté saisi année par année, comme sur l'avis d'imposition. */
	public record PlafondSaisi(Integer annee, BigDecimal montant) {
	}

	/**
	 * Saisie. plafondsDetailles faux : plafondAnnee est le total disponible (avec les reports), valable cette année
	 * seulement. Profil vide : gestion libre, partFondsEurosPct choisie. Taux et frais en %.
	 */
	public record Demande(Integer ageActuel, Integer ageDepart, BigDecimal versementInitial, BigDecimal versementMensuel,
			BigDecimal versementAnnuel, BigDecimal plafondAnnee, Boolean plafondsDetailles, List<PlafondSaisi> reports,
			BigDecimal revenuProfessionnel, Boolean utiliserPlafondConjoint, BigDecimal plafondConjoint,
			Integer ageConjoint, Integer tmi, Boolean modePrecis, BigDecimal revenuImposable, BigDecimal parts,
			ProfilGestion profil, BigDecimal partFondsEurosPct, BigDecimal rendementFondsEurosPct,
			BigDecimal rendementUcPct, BigDecimal fraisFondsEurosPct, BigDecimal fraisUcPct, BigDecimal fraisVersementPct,
			TypeSortie sortie,
			BigDecimal partCapitalPct, Integer tmiRetraite) {
	}

	public record Gestion(ProfilGestion profil, BigDecimal partFondsEurosPct, BigDecimal rendementUcPct,
			BigDecimal fraisUcPct) {
	}

	/** Une ligne de la grille de sécurisation : à partir de anneesMin années avant le départ. */
	public record Palier(ProfilGestion profil, int anneesMin, BigDecimal partSecuriseePct) {
	}

	public record Limites(int ageActuelMin, int ageActuelMax, int ageDepartMin, int ageDepartMax, int ageDepartDefaut,
			BigDecimal versementMax, BigDecimal rendementMaxPct, BigDecimal fraisMaxPct,
			BigDecimal fraisVersementMaxPct) {
	}

	/** Hypothèses affichées et valeurs pré-remplies ; provisoires : rendements des UC et taux de conversion. */
	public record Hypotheses(int anneeEnCours, BigDecimal rendementFondsEurosPct, LocalDate dateTauxFondsEuros,
			BigDecimal fraisFondsEurosPct, List<Gestion> profils, Gestion gestionLibre, List<Palier> grille,
			boolean provisoires, Map<Integer, BigDecimal> tauxConversionPct, BigDecimal plafondMinimum,
			List<Integer> tmis, BigDecimal fraisVersementPct, Limites limites, FiscalitePer.Valeurs fiscalite,
			List<String> mentions) {
	}

	/** Une année civile ; palier : années avant le départ du palier de la grille (vide en gestion libre). */
	public record Annee(int annee, int age, BigDecimal verse, BigDecimal deduit, BigDecimal nonDeduit,
			BigDecimal economie, BigDecimal partFondsEurosPct, Integer palier, BigDecimal capital) {
	}

	public record Plafond(int annee, BigDecimal montant, int jusquEn) {
	}

	/** Message à afficher : code (AGE_LIMITE, TMI_ZERO, PLAFOND_DEPASSE, PLAFOND_PERDU, DETAILLER_PLAFONDS, ...). */
	public record Message(String code, String texte) {
	}

	/** Sortie en capital (sur la part en capital) ; optionBareme : impôt et prélèvements des gains au barème. */
	public record Capital(BigDecimal montant, BigDecimal impotVersements, BigDecimal impotGains,
			BigDecimal prelevementsGains, BigDecimal optionBareme, BigDecimal capitalNet) {
	}

	public record Rente(BigDecimal capitalConverti, BigDecimal tauxConversionPct, BigDecimal renteBrute,
			BigDecimal impot, BigDecimal prelevementsSociaux, BigDecimal renteNette, BigDecimal renteNetteMensuelle) {
	}

	/**
	 * Recette 17/12/2026 : gainFiscalReel = part en capital × économies pendant l'épargne (economiesPartCapital) − impôt
	 * sur les versements déduits de cette partie. Sortie en capital : toutes les économies ; en rente : 0.
	 */
	public record Bilan(BigDecimal economies, BigDecimal economiesPartCapital, BigDecimal impotVersements,
			BigDecimal gainFiscalReel,
			BigDecimal rendementNetAnnuelPct) {
	}

	public record Sortie(TypeSortie type, BigDecimal partCapitalPct, Capital capital, Rente rente, Bilan bilan) {
	}

	/** Mode précis (recette 17/12/2026) : impôt du foyer avant et après le versement déduit de la première année. */
	public record ImpotPremiereAnnee(int annee, BigDecimal impotAvant, BigDecimal impotApres) {
	}

	/**
	 * impotPremiereAnnee : vide hors mode précis. montantInvesti : versements moins les frais sur versement ; fraisEstimes :
	 * frais de gestion et sur versement (CU-708).
	 */
	public record Resultat(BigDecimal versementsCumules, BigDecimal versementsDeduits, BigDecimal versementsNonDeduits,
			BigDecimal montantInvesti, BigDecimal capital, BigDecimal gains, BigDecimal fraisEstimes,
			BigDecimal economiesImpot,
			BigDecimal effortReel, ImpotPremiereAnnee impotPremiereAnnee, List<Annee> annees,
			List<Plafond> plafondsRestants, List<Message> messages, Sortie sortie) {
	}

	/** CU-708 : mêmes saisies, seuls les frais changent ; ecart : différence des deux capitaux arrondis, sans signe. */
	public record Comparaison(Resultat avecVosValeurs, Resultat avecNosFrais, BigDecimal ecart) {
	}

	private record Frais(BigDecimal fondsEurosPct, BigDecimal ucPct, BigDecimal versementPct) {
	}

	/** Saisie hors limites : un message par champ (400) ; aucun résultat. */
	public static class SimulationRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final transient Map<String, String> champs;

		SimulationRefusee(Map<String, String> champs) {
			super("Vérifiez les champs signalés.");
			this.champs = champs;
		}

		public Map<String, String> getChamps() {
			return champs;
		}

	}

	@Transactional(readOnly = true)
	public Hypotheses hypotheses() {
		exigerActive();
		ParametresSimulateurPer.Valeurs p = parametres.enVigueur();
		FiscalitePer.Valeurs f = fiscalite.enVigueur();
		ParametresPublics.Vue vue = publics.lire();
		int annee = dateMetier.aujourdhui().getYear();
		List<GrilleHorizonPer> grille = gestion.grille();
		List<Gestion> profils = Stream.of(ProfilGestion.values())
				.map(profil -> new Gestion(profil, partProfil(grille, profil), p.rendementUcPct(profil), fraisUc(profil)))
				.toList();
		List<Palier> paliers = grille.stream()
				.sorted(Comparator.comparing(GrilleHorizonPer::getProfil).thenComparing(GrilleHorizonPer::getAnneesMin))
				.map(g -> new Palier(g.getProfil(), g.getAnneesMin(), securisee(g)))
				.toList();
		Map<Integer, BigDecimal> conversion = Paliers
				.lire(p.tauxConversionParAge()).enListe();
		Limites limites = new Limites(p.ageActuelMin(), p.ageActuelMax(), p.ageDepartMin(), p.ageDepartMax(),
				p.ageDepartDefaut(), p.versementMax(), p.rendementMaxPct(), p.fraisMaxPct(), p.fraisVersementMaxPct());
		List<String> mentions = MENTIONS.stream().map(vue.mentions()::get).filter(Objects::nonNull).toList();
		return new Hypotheses(annee, rendementFondsEuros(vue), vue.fondsEurosPer().dateMiseAJour(),
				fraisFondsEuros(), profils,
				new Gestion(null, null, p.rendementUcPct(null), fraisUc(null)), paliers, !p.valideConformite(),
				conversion, arrondi(f.plafond(annee, null)), tmis(), fraisVersement(vue), limites, f,
				mentions);
	}

	@Transactional(readOnly = true)
	@LogMetier(message = "simulation PER calculée", messageEchec = "simulation PER refusée")
	public Comparaison simuler(Demande d) {
		exigerActive();
		ParametresSimulateurPer.Valeurs p = parametres.enVigueur();
		LocalDate aujourdhui = dateMetier.aujourdhui();
		valider(d, p, tmis(), aujourdhui.getYear());
		Resultat saisi = resultat(d, p, aujourdhui,
				new Frais(d.fraisFondsEurosPct(), d.fraisUcPct(), d.fraisVersementPct()));
		Resultat nous = resultat(d, p, aujourdhui,
				new Frais(fraisFondsEuros(), fraisUc(d.profil()), fraisVersement(publics.lire())));
		return new Comparaison(saisi, nous, saisi.capital().subtract(nous.capital()).abs());
	}

	/**
	 * CU-708 : capital estimé au départ avec les frais et les hypothèses de la banque, en gestion pilotée (encadré « Votre
	 * simulation » de la souscription). L'impôt ne change pas le capital : plafond et TMI à 0.
	 */
	@Transactional(readOnly = true)
	public BigDecimal estimer(int ageActuel, Integer ageDepart, BigDecimal versementInitial,
			BigDecimal versementMensuel, BigDecimal versementAnnuel, ProfilGestion profil) {
		exigerActive();
		ParametresSimulateurPer.Valeurs p = parametres.enVigueur();
		ParametresPublics.Vue vue = publics.lire();
		LocalDate aujourdhui = dateMetier.aujourdhui();
		Integer tmi = tmis().getFirst();
		Demande d = new Demande(ageActuel, ageDepart, versementInitial, versementMensuel, versementAnnuel,
				BigDecimal.ZERO, false, null, null, false, null, null, tmi, false, null, null, profil, null,
				rendementFondsEuros(vue), p.rendementUcPct(profil), fraisFondsEuros(), fraisUc(profil),
				fraisVersement(vue), TypeSortie.CAPITAL, null, tmi);
		valider(d, p, tmis(), aujourdhui.getYear());
		return resultat(d, p, aujourdhui, new Frais(d.fraisFondsEurosPct(), d.fraisUcPct(), d.fraisVersementPct()))
				.capital();
	}

	private Resultat resultat(Demande d, ParametresSimulateurPer.Valeurs p, LocalDate aujourdhui, Frais frais) {
		FiscalitePer.Valeurs f = fiscalite.enVigueur();
		int anneeDebut = aujourdhui.getYear();
		List<GrilleHorizonPer> grille = gestion.grille();
		boolean pilotee = d.profil() != null;
		double partLibre = pilotee ? 0 : fraction(d.partFondsEurosPct());
		boolean conjointPossible = Boolean.TRUE.equals(d.utiliserPlafondConjoint()) && d.ageConjoint() < f.ageLimiteDeduction();
		boolean detailles = Boolean.TRUE.equals(d.plafondsDetailles());
		List<CalculPer.Report> reports = !detailles || d.reports() == null ? List.of()
				: d.reports().stream().filter(r -> r.montant() != null && r.montant().signum() > 0)
						.map(r -> new CalculPer.Report(r.annee(), r.montant().doubleValue(),
								r.annee() + f.dureeReport(r.annee())))
						.toList();
		Double revenuPro = d.revenuProfessionnel() == null ? null : d.revenuProfessionnel().doubleValue();
		var entree = new CalculPer.Entree(anneeDebut, aujourdhui.getMonthValue() - 1, d.ageActuel(), d.ageDepart(),
				f.ageLimiteDeduction(), montant(d.versementInitial()), montant(d.versementMensuel()),
				montant(d.versementAnnuel()), d.plafondAnnee().doubleValue(), detailles, reports,
				conjointPossible ? d.plafondConjoint().doubleValue() : 0, annee -> f.plafond(annee, revenuPro),
				f::dureeReport, economie(d), r -> pilotee ? partSecurisee(grille, d.profil(), r) / POURCENT : partLibre,
				pilotee, fraction(d.rendementFondsEurosPct()), fraction(d.rendementUcPct()),
				fraction(frais.fondsEurosPct()), fraction(frais.ucPct()), fraction(frais.versementPct()));
		CalculPer.Projection projection = CalculPer.projeter(entree);
		double sansFrais = CalculPer.capitalSansFrais(entree);
		List<Annee> annees = projection.annees().stream().map(a -> new Annee(a.annee(), a.age(), arrondi(a.verse()),
				arrondi(a.deduit()), arrondi(a.nonDeduit()), arrondi(a.economie()),
				BigDecimal.valueOf(a.partFondsEuros() * POURCENT).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros(),
				pilotee ? palier(grille, d.profil(), d.ageDepart() - a.age()) : null, arrondi(a.capital()))).toList();
		List<Plafond> restants = projection.plafondsRestants().stream()
				.map(r -> new Plafond(r.annee(), arrondi(r.montant()), r.jusquEn())).toList();
		int moisFin = projection.annees().size() * MOIS - entree.moisDebut();
		Sortie sortie = sortie(projection, d.sortie() == null ? TypeSortie.CAPITAL : d.sortie(), partCapital(d),
				d.tmiRetraite() / POURCENT, d.ageDepart(), p.tauxConversion(d.ageDepart()), f, moisFin);
		return new Resultat(arrondi(projection.verse()), arrondi(projection.verseDeduit()),
				arrondi(projection.verseNonDeduit()),
				arrondi(projection.verse() * (1 - fraction(frais.versementPct()))), arrondi(projection.capital()),
				arrondi(projection.capital() - projection.verse()), arrondi(sansFrais - projection.capital()),
				arrondi(projection.economies()), arrondi(projection.verse() - projection.economies()),
				impotPremiereAnnee(d, projection.annees().getFirst()), annees, restants,
				messages(d, f, projection, anneeDebut, detailles), sortie);
	}

	/**
	 * CU-557 (PER-29) : sortie au départ. Capital : versements déduits × TMI retraite, versements non déduits exonérés,
	 * gains au taux forfaitaire + prélèvements sociaux. Rente : capital × taux de conversion, répartie au prorata des
	 * deux compteurs ; part déduite imposée après abattement, part non déduite sur la fraction selon l'âge ;
	 * prélèvements sociaux sur la fraction selon l'âge de toute la rente. CU-708, contrat en perte : la part perdue n'est pas
	 * imposée (BOI-RSA-PENS-30-10-20) ; la perte est répartie entre versements déduits et non déduits au prorata de leurs
	 * montants.
	 */
	static Sortie sortie(CalculPer.Projection projection, TypeSortie type, double partCapital, double tmiRetraite,
			int ageDepart, double tauxConversion, FiscalitePer.Valeurs f, int moisFin) {
		double capital = projection.capital();
		double gains = Math.max(0, capital - projection.verse());
		Capital enCapital = null;
		BigDecimal impotVersements = BigDecimal.ZERO;
		Double rendement = null;
		if (type != TypeSortie.RENTE) {
			double partConservee = projection.verse() > 0 ? Math.min(1, capital / projection.verse()) : 1;
			double impotV = partCapital * projection.verseDeduit() * partConservee * tmiRetraite;
			double g = partCapital * gains;
			double net = partCapital * capital - impotV - g * f.tauxForfaitaire() - g * f.tauxPrelevementsSociaux();
			impotVersements = arrondi(impotV);
			BigDecimal impotGains = arrondi(g * f.tauxForfaitaire());
			BigDecimal prelevements = arrondi(g * f.tauxPrelevementsSociaux());
			BigDecimal montant = arrondi(partCapital * capital);
			enCapital = new Capital(montant, impotVersements, impotGains, prelevements,
					arrondi(g * (tmiRetraite + f.tauxPrelevementsSociaux())),
					montant.subtract(impotVersements).subtract(impotGains).subtract(prelevements));
			List<double[]> flux = projection.flux().stream().map(x -> new double[] { x[0], x[1] * partCapital }).toList();
			rendement = CalculPer.rendementAnnuel(flux, net, moisFin);
		}
		Rente rente = null;
		if (type != TypeSortie.CAPITAL) {
			double converti = (1 - partCapital) * capital;
			double brute = converti * tauxConversion;
			double partDeduite = capital > 0 ? projection.capitalDeduit() / capital : 0;
			double fraction = f.fractionRente(ageDepart);
			double impot = brute * partDeduite * (1 - f.abattementRente()) * tmiRetraite
					+ brute * (1 - partDeduite) * fraction * tmiRetraite;
			double prelevements = brute * fraction * f.tauxPrelevementsSociaux();
			double nette = brute - impot - prelevements;
			rente = new Rente(arrondi(converti),
					BigDecimal.valueOf(tauxConversion * POURCENT).setScale(2, RoundingMode.HALF_UP), arrondi(brute),
					arrondi(impot), arrondi(prelevements), arrondi(nette), arrondi(nette / MOIS));
		}
		BigDecimal economies = arrondi(projection.economies());
		BigDecimal economiesCapital = type == TypeSortie.RENTE ? BigDecimal.ZERO
				: arrondi(partCapital * projection.economies());
		Bilan bilan = new Bilan(economies, economiesCapital, impotVersements, economiesCapital.subtract(impotVersements),
				rendement == null ? null : BigDecimal.valueOf(rendement * POURCENT).setScale(2, RoundingMode.HALF_UP));
		return new Sortie(type, BigDecimal.valueOf(partCapital * POURCENT).setScale(0, RoundingMode.HALF_UP), enCapital,
				rente, bilan);
	}

	private List<Message> messages(Demande d, FiscalitePer.Valeurs f, CalculPer.Projection projection, int anneeDebut,
			boolean detailles) {
		List<Message> messages = new ArrayList<>();
		if (Boolean.TRUE.equals(d.utiliserPlafondConjoint()) && d.ageConjoint() >= f.ageLimiteDeduction()) {
			messages.add(new Message("CONJOINT_AGE_LIMITE", "Le plafond de votre conjoint ne peut pas être utilisé : il a "
					+ f.ageLimiteDeduction() + " ans ou plus."));
		}
		if (projection.annees().stream().anyMatch(a -> a.age() >= f.ageLimiteDeduction() && a.verse() > 0)) {
			messages.add(new Message("AGE_LIMITE", "Les versements faits à partir de vos " + f.ageLimiteDeduction()
					+ " ans ne sont pas déductibles : ils ne génèrent aucune économie d'impôt, mais ils sont exonérés "
					+ "à la sortie (seuls leurs gains sont imposés)."));
		}
		boolean deduit = projection.verseDeduit() > 0;
		if (deduit && projection.economies() < 0.5) {
			messages.add(new Message("TMI_ZERO", "Avec une TMI à 0 %, la déduction ne vous fait économiser aucun impôt : "
					+ "vous pouvez choisir de ne pas déduire vos versements, ils seront alors exonérés à la sortie."));
		}
		double depasse = projection.annees().stream().filter(a -> a.age() < f.ageLimiteDeduction())
				.mapToDouble(CalculPer.Annee::nonDeduit).sum();
		if (depasse >= 0.5) {
			messages.add(new Message("PLAFOND_DEPASSE", euros(arrondi(depasse))
					+ " de versements dépassent vos plafonds : ils ne sont pas déduits et ne donnent pas d'économie "
					+ "d'impôt, mais ils seront exonérés à la sortie (seuls leurs gains sont imposés)."));
		}
		if (projection.resteAnneeEnCours() >= 0.5 && d.ageActuel() < f.ageLimiteDeduction()) {
			messages.add(new Message("RESTE_ANNEE", "Il vous reste jusqu'au 31/12/" + anneeDebut
					+ " pour utiliser votre plafond " + anneeDebut + "."));
		}
		if (detailles) {
			projection.plafondsPerdus().stream().filter(r -> r.montant() >= 0.5)
					.forEach(r -> messages.add(new Message("PLAFOND_PERDU", euros(arrondi(r.montant())) + " de plafond "
							+ r.annee() + " seront perdus au 31/12/" + anneeDebut + ".")));
		} else {
			messages.add(new Message("DETAILLER_PLAFONDS", "Détailler mes plafonds par année (voir mon avis d'imposition)"));
		}
		return messages;
	}

	private ImpotPremiereAnnee impotPremiereAnnee(Demande d, CalculPer.Annee premiere) {
		if (!Boolean.TRUE.equals(d.modePrecis())) {
			return null;
		}
		List<BaremesImpot.Tranche> tranches = baremes.annees().getFirst().tranches();
		double revenu = d.revenuImposable().doubleValue();
		double parts = d.parts().doubleValue();
		return new ImpotPremiereAnnee(premiere.annee(), arrondi(FiscalitePer.impotBareme(revenu, parts, tranches)),
				arrondi(FiscalitePer.impotBareme(revenu - premiere.deduit(), parts, tranches)));
	}

	private DoubleUnaryOperator economie(Demande d) {
		if (!Boolean.TRUE.equals(d.modePrecis())) {
			double tmi = d.tmi() / POURCENT;
			return deduit -> deduit * tmi;
		}
		List<BaremesImpot.Tranche> tranches = baremes.annees().getFirst().tranches();
		double revenu = d.revenuImposable().doubleValue();
		double parts = d.parts().doubleValue();
		double avant = FiscalitePer.impotBareme(revenu, parts, tranches);
		return deduit -> avant - FiscalitePer.impotBareme(revenu - deduit, parts, tranches);
	}

	private void valider(Demande d, ParametresSimulateurPer.Valeurs p, List<Integer> tmis, int anneeDebut) {
		if (d == null) {
			throw new SimulationRefusee(Map.of(VERSEMENT_INITIAL, "Saisissez un versement."));
		}
		Map<String, String> champs = new LinkedHashMap<>();
		validerAges(d, p, champs);
		validerVersements(d, p, champs);
		validerPlafonds(d, anneeDebut, champs);
		validerImpot(d, p, tmis, champs);
		validerGestionEtSortie(d, p, tmis, champs);
		if (!champs.isEmpty()) {
			throw new SimulationRefusee(champs);
		}
	}

	private static void validerAges(Demande d, ParametresSimulateurPer.Valeurs p, Map<String, String> champs) {
		if (d.ageActuel() == null || d.ageActuel() < p.ageActuelMin() || d.ageActuel() > p.ageActuelMax()) {
			champs.put("ageActuel", "Votre âge doit être compris entre " + p.ageActuelMin() + " et " + p.ageActuelMax()
					+ ANS);
		}
		if (d.ageDepart() == null || d.ageDepart() < p.ageDepartMin() || d.ageDepart() > p.ageDepartMax()) {
			champs.put("ageDepart", "L'âge de départ doit être compris entre " + p.ageDepartMin() + " et "
					+ p.ageDepartMax() + ANS);
		} else if (d.ageActuel() != null && d.ageDepart() <= d.ageActuel()) {
			champs.put("ageDepart", "L'âge de départ doit être supérieur à votre âge actuel.");
		}
	}

	private static void validerVersements(Demande d, ParametresSimulateurPer.Valeurs p, Map<String, String> champs) {
		versement(champs, VERSEMENT_INITIAL, "Le versement initial", d.versementInitial(), p.versementMax());
		versement(champs, "versementMensuel", "Le versement mensuel", d.versementMensuel(), p.versementMax());
		versement(champs, "versementAnnuel", "Le versement annuel", d.versementAnnuel(), p.versementMax());
		if (!champs.containsKey(VERSEMENT_INITIAL) && Stream.of(d.versementInitial(), d.versementMensuel(),
				d.versementAnnuel()).noneMatch(v -> v != null && v.signum() > 0)) {
			champs.put(VERSEMENT_INITIAL, "Saisissez au moins un versement.");
		}
	}

	private static void validerPlafonds(Demande d, int anneeDebut, Map<String, String> champs) {
		if (!montantValide(d.plafondAnnee())) {
			champs.put("plafondAnnee", "Saisissez votre plafond disponible (0 € ou plus).");
		}
		if (Boolean.TRUE.equals(d.plafondsDetailles()) && d.reports() != null
				&& d.reports().stream().anyMatch(r -> !reportValide(r, anneeDebut))) {
			champs.put("reports", "Chaque plafond reporté doit porter sur une année passée et un montant de 0 € ou plus.");
		}
		if (d.revenuProfessionnel() != null && !montantValide(d.revenuProfessionnel())) {
			champs.put("revenuProfessionnel", "Le revenu professionnel doit être de 0 € ou plus.");
		}
	}

	private static boolean reportValide(PlafondSaisi r, int anneeDebut) {
		return r.annee() != null && r.annee() < anneeDebut && r.annee() >= anneeDebut - REPORTS_MAX_ANS
				&& (r.montant() == null || montantValide(r.montant()));
	}

	private static void validerImpot(Demande d, ParametresSimulateurPer.Valeurs p, List<Integer> tmis,
			Map<String, String> champs) {
		if (Boolean.TRUE.equals(d.utiliserPlafondConjoint())) {
			validerConjoint(d, p, champs);
		}
		if (!Boolean.TRUE.equals(d.modePrecis())) {
			if (d.tmi() == null || !tmis.contains(d.tmi())) {
				champs.put("tmi", "Choisissez votre tranche marginale d'imposition.");
			}
			return;
		}
		if (!montantValide(d.revenuImposable()) || d.revenuImposable().signum() == 0) {
			champs.put("revenuImposable", "Saisissez le revenu net imposable de votre foyer.");
		}
		if (d.parts() == null || d.parts().compareTo(BigDecimal.ONE) < 0 || d.parts().compareTo(PARTS_MAX) > 0
				|| d.parts().stripTrailingZeros().scale() > 2) {
			champs.put("parts", "Le nombre de parts doit être compris entre 1 et 20.");
		}
	}

	private static void validerConjoint(Demande d, ParametresSimulateurPer.Valeurs p, Map<String, String> champs) {
		if (!montantValide(d.plafondConjoint())) {
			champs.put("plafondConjoint", "Saisissez le plafond disponible de votre conjoint (0 € ou plus).");
		}
		if (d.ageConjoint() == null || d.ageConjoint() < p.ageActuelMin() || d.ageConjoint() > AGE_MAX) {
			champs.put("ageConjoint", "L'âge de votre conjoint doit être compris entre " + p.ageActuelMin() + " et "
					+ AGE_MAX + ANS);
		}
	}

	private static void validerGestionEtSortie(Demande d, ParametresSimulateurPer.Valeurs p, List<Integer> tmis,
			Map<String, String> champs) {
		if (d.profil() == null && !taux(d.partFondsEurosPct(), CENT)) {
			champs.put("partFondsEurosPct", "La part en fonds en euros doit être comprise entre 0 et 100 %.");
		}
		limite(champs, "rendementFondsEurosPct", d.rendementFondsEurosPct(), p.rendementMaxPct(), false);
		limite(champs, "rendementUcPct", d.rendementUcPct(), p.rendementMaxPct(), false);
		limite(champs, "fraisFondsEurosPct", d.fraisFondsEurosPct(), p.fraisMaxPct(), true);
		limite(champs, "fraisUcPct", d.fraisUcPct(), p.fraisMaxPct(), true);
		limite(champs, "fraisVersementPct", d.fraisVersementPct(), p.fraisVersementMaxPct(), true);
		if (d.sortie() == TypeSortie.MIXTE && !taux(d.partCapitalPct(), CENT)) {
			champs.put("partCapitalPct", "La part en capital doit être comprise entre 0 et 100 %.");
		}
		if (d.tmiRetraite() == null || !tmis.contains(d.tmiRetraite())) {
			champs.put("tmiRetraite", "Choisissez votre tranche marginale d'imposition estimée à la retraite.");
		}
	}

	private static void versement(Map<String, String> champs, String champ, String libelle, BigDecimal valeur,
			BigDecimal max) {
		if (valeur != null && !montantValide(valeur)) {
			champs.put(champ, libelle + " doit être de 0 € ou plus.");
		} else if (valeur != null && valeur.compareTo(max) > 0) {
			champs.put(champ, libelle + " ne doit pas dépasser " + euros(max) + ".");
		}
	}

	/** Scénario 6, CU-708 : le message rappelle les limites (« Les frais doivent être compris entre 0 et 5 % »). */
	private static void limite(Map<String, String> champs, String champ, BigDecimal valeur, BigDecimal max,
			boolean frais) {
		if (!taux(valeur, max)) {
			champs.put(champ, (frais ? "Les frais doivent être compris" : "Le rendement doit être compris")
					+ " entre 0 et " + pourcent(max) + ".");
		}
	}

	private static boolean taux(BigDecimal valeur, BigDecimal max) {
		return valeur != null && valeur.signum() >= 0 && valeur.compareTo(max) <= 0
				&& valeur.stripTrailingZeros().scale() <= 2;
	}

	private static boolean montantValide(BigDecimal valeur) {
		return valeur != null && valeur.signum() >= 0 && valeur.stripTrailingZeros().scale() <= 2;
	}

	/** Taux de la TMI possibles : ceux du dernier barème de l'impôt connu. */
	private List<Integer> tmis() {
		return baremes.annees().getFirst().tranches().stream().map(BaremesImpot.Tranche::taux).distinct().sorted()
				.toList();
	}

	private static BigDecimal partProfil(List<GrilleHorizonPer> grille, ProfilGestion profil) {
		return grille.stream().filter(g -> g.getProfil() == profil)
				.max(Comparator.comparingInt(GrilleHorizonPer::getAnneesMin)).map(GrilleHorizonPer::getPartFondsEurosPct)
				.orElseThrow(() -> new IllegalStateException("Grille PER absente : " + profil));
	}

	private static GrilleHorizonPer ligne(List<GrilleHorizonPer> grille, ProfilGestion profil, int anneesRestantes) {
		List<GrilleHorizonPer> duProfil = grille.stream().filter(g -> g.getProfil() == profil).toList();
		return duProfil.stream().filter(g -> g.getAnneesMin() <= anneesRestantes)
				.max(Comparator.comparingInt(GrilleHorizonPer::getAnneesMin))
				.orElseGet(() -> duProfil.stream().min(Comparator.comparingInt(GrilleHorizonPer::getAnneesMin))
						.orElseThrow(() -> new IllegalStateException("Grille PER absente : " + profil)));
	}

	/** Part sécurisée (%) d'un palier : la plus grande entre la part en fonds en euros et la part à faible risque. */
	private static BigDecimal securisee(GrilleHorizonPer g) {
		return g.getPartFondsEurosPct().max(g.getPartMinFaibleRisquePct());
	}

	static double partSecurisee(List<GrilleHorizonPer> grille, ProfilGestion profil, int anneesRestantes) {
		return securisee(ligne(grille, profil, anneesRestantes)).doubleValue();
	}

	private static int palier(List<GrilleHorizonPer> grille, ProfilGestion profil, int anneesRestantes) {
		return ligne(grille, profil, anneesRestantes).getAnneesMin();
	}

	/** Gestion libre : frais des unités de compte ; profil (gestion pilotée) : plus le surcoût de gestion pilotée. */
	private BigDecimal fraisUc(ProfilGestion profil) {
		Stream<TypeFrais> types = profil == null ? Stream.of(TypeFrais.UNITES_DE_COMPTE)
				: Stream.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.GESTION_PILOTEE);
		return types.map(t -> tarifs.taux(Produit.PER, t)).filter(Objects::nonNull).reduce(BigDecimal.ZERO,
				BigDecimal::add);
	}

	private BigDecimal fraisFondsEuros() {
		return nonVide(tarifs.taux(Produit.PER, TypeFrais.FONDS_EUROS));
	}

	/** 0 % si le paramètre est vide : le contrat investit tout le versement (CU-708). */
	private static BigDecimal fraisVersement(ParametresPublics.Vue vue) {
		return nonVide(vue.fraisEntreePct().get(Produit.PER));
	}

	private static BigDecimal rendementFondsEuros(ParametresPublics.Vue vue) {
		return nonVide(vue.fondsEurosPer().tauxBrutVisePct());
	}

	private static BigDecimal nonVide(BigDecimal taux) {
		return taux == null ? BigDecimal.ZERO : taux;
	}

	private static double partCapital(Demande d) {
		TypeSortie type = d.sortie() == null ? TypeSortie.CAPITAL : d.sortie();
		return switch (type) {
		case CAPITAL -> 1;
		case RENTE -> 0;
		case MIXTE -> fraction(d.partCapitalPct());
		};
	}

	private static double montant(BigDecimal valeur) {
		return valeur == null ? 0 : valeur.doubleValue();
	}

	private static double fraction(BigDecimal pourcentage) {
		return pourcentage.doubleValue() / POURCENT;
	}

	static BigDecimal arrondi(double euros) {
		return BigDecimal.valueOf(euros).setScale(0, RoundingMode.HALF_UP);
	}

	private static String euros(BigDecimal montant) {
		return String.format(java.util.Locale.FRANCE, "%,.0f €", montant).replace('\u202F', ' ').replace('\u00A0', ' ');
	}

	private static String pourcent(BigDecimal taux) {
		return taux.stripTrailingZeros().toPlainString().replace('.', ',') + " %";
	}

	private void exigerActive() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

}
