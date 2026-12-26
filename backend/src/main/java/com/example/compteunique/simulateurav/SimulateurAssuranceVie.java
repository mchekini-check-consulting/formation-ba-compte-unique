package com.example.compteunique.simulateurav;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.ParametresPublics;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ParametresGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.QuotaNonCoteAv;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Frequence;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Projection;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TypeFrais;

/**
 * CU-548 (AV-18) et CU-549 (AV-19) : simulateur d'assurance vie, ouvert sans connexion (landing page) et depuis la
 * rubrique Simulateurs de l'espace. Rien n'est enregistré : ni la saisie ni le résultat (BA, 17/12/2026). Toutes les
 * valeurs viennent des paramètres : hypothèses et limites du simulateur, fiscalité, taux et frais en vigueur de
 * l'assurance vie, part du fonds en euros de la gestion pilotée, mentions.
 * <ul>
 * <li>Profil prudent, équilibré ou dynamique = gestion pilotée : frais des unités de compte + surcoût de gestion
 * pilotée. Sans profil = gestion libre, répartition au choix.</li>
 * <li>Frais du fonds en euros : ceux des conditions tarifaires ; vides, la valeur provisoire du simulateur.</li>
 * </ul>
 */
@Service
@Loggable
public class SimulateurAssuranceVie {

	static final String INTERRUPTEUR = "simulateur-av";
	private static final String VERSEMENT_INITIAL = "versementInitial";
	static final String INDISPONIBLE = "Le simulateur d'assurance vie sera bientôt disponible.";
	static final List<String> MENTIONS = List.of("estimation-non-contractuelle", "taux-non-garanti", "perte-capital-uc");

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final double POURCENT = 100;

	private final Fonctionnalites fonctionnalites;
	private final ParametresSimulateurAv parametres;
	private final FiscaliteAssuranceVie fiscalite;
	private final ParametresTarifaires tarifs;
	private final ParametresGestion gestion;
	private final ParametresPublics publics;

	public SimulateurAssuranceVie(Fonctionnalites fonctionnalites, ParametresSimulateurAv parametres,
			FiscaliteAssuranceVie fiscalite, ParametresTarifaires tarifs, ParametresGestion gestion,
			ParametresPublics publics) {
		this.fonctionnalites = fonctionnalites;
		this.parametres = parametres;
		this.fiscalite = fiscalite;
		this.tarifs = tarifs;
		this.gestion = gestion;
		this.publics = publics;
	}

	/** Saisie ; profil vide : gestion libre, partFondsEurosPct choisie. Taux et frais en %. */
	public record Demande(BigDecimal versementInitial, BigDecimal versementProgramme, Frequence frequence,
			Integer dureeAns, ProfilGestion profil, BigDecimal partFondsEurosPct, BigDecimal rendementFondsEurosPct,
			BigDecimal rendementUcPct, BigDecimal fraisFondsEurosPct, BigDecimal fraisUcPct, BigDecimal fraisVersementPct,
			Boolean couple) {
	}

	/** Valeurs par défaut d'un mode de gestion ; profil et part vides en gestion libre. */
	public record Gestion(ProfilGestion profil, BigDecimal partFondsEurosPct, BigDecimal rendementUcPct,
			BigDecimal fraisUcPct) {
	}

	public record Limites(BigDecimal versementInitialMin, BigDecimal versementMax, int dureeMinAns, int dureeMaxAns,
			BigDecimal rendementMaxPct, BigDecimal fraisMaxPct, BigDecimal fraisVersementMaxPct) {
	}

	/**
	 * Hypothèses affichées et valeurs pré-remplies. fraisVersementPct : frais sur versement de l'assurance vie (0 %
	 * si le paramètre est vide : le contrat investit tout le versement). Provisoires : rendements des unités de compte non validés par la conformité, frais du fonds en euros
	 * absents des conditions tarifaires.
	 */
	public record Hypotheses(BigDecimal rendementFondsEurosPct, LocalDate dateTauxFondsEuros,
			BigDecimal fraisFondsEurosPct, boolean fraisFondsEurosProvisoires, List<Gestion> profils,
			Gestion gestionLibre, boolean rendementsUcProvisoires, BigDecimal fraisVersementPct, Limites limites,
			FiscaliteAssuranceVie.Valeurs fiscalite, List<String> mentions) {
	}

	/** Fin d'une année du contrat : versements cumulés, gains (capital − versements) et capital. */
	public record Annee(int annee, BigDecimal verse, BigDecimal gains, BigDecimal capital) {
	}

	/**
	 * AV-19 : rachat total à la fin de la durée. abattement : vide avant l'ancienneté de référence ; anneesRestantes et
	 * economieImpot : vides à partir de cette ancienneté (impôt des mêmes gains si la sortie attendait jusque-là).
	 * CU-708 : fraisVersement, déduits des gains ; gainsSoumis, base des prélèvements sociaux à la sortie.
	 */
	public record Sortie(int ancienneteAns, BigDecimal gainsFondsEuros, BigDecimal gainsUc, BigDecimal fraisVersement,
			BigDecimal gainsSoumis, BigDecimal abattement,
			BigDecimal impot, BigDecimal prelevementsSociaux, BigDecimal capitalNet, Integer anneesRestantes,
			BigDecimal economieImpot) {
	}

	/** montantInvesti : versements moins les frais sur versement ; fraisEstimes : frais de gestion et sur versement. */
	public record Resultat(BigDecimal versementsCumules, BigDecimal montantInvesti, BigDecimal capital, BigDecimal gains, BigDecimal fraisEstimes,
			BigDecimal partFondsEurosPct, List<Annee> annees, Sortie sortie) {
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
		ParametresSimulateurAv.Valeurs p = parametres.enVigueur();
		BigDecimal fraisEurosTarif = tarifs.taux(Produit.AV, TypeFrais.FONDS_EUROS);
		ParametresPublics.Vue vue = publics.lire();
		List<Gestion> profils = gestion.quotas().stream()
				.map(q -> new Gestion(q.getProfil(), q.getPartFondsEurosPct(), p.rendementUcPct(q.getProfil()),
						fraisUc(q.getProfil())))
				.toList();
		Limites limites = new Limites(p.versementInitialMin(), p.versementMax(), p.dureeMinAns(), p.dureeMaxAns(),
				p.rendementMaxPct(), p.fraisMaxPct(), p.fraisVersementMaxPct());
		List<String> mentions = MENTIONS.stream().map(vue.mentions()::get).filter(Objects::nonNull).toList();
		return new Hypotheses(rendementFondsEuros(vue), vue.fondsEurosAv().dateMiseAJour(),
				fraisFondsEuros(p), fraisEurosTarif == null,
				profils, new Gestion(null, null, p.rendementUcPct(null), fraisUc(null)), !p.valideConformite(),
				fraisVersement(vue), limites, fiscalite.enVigueur(), mentions);
	}

	@Transactional(readOnly = true)
	@LogMetier(message = "simulation d'assurance vie calculée", messageEchec = "simulation d'assurance vie refusée")
	public Comparaison simuler(Demande d) {
		exigerActive();
		ParametresSimulateurAv.Valeurs p = parametres.enVigueur();
		valider(d, p);
		Resultat saisi = resultat(d, new Frais(d.fraisFondsEurosPct(), d.fraisUcPct(), d.fraisVersementPct()));
		Resultat nous = resultat(d, new Frais(fraisFondsEuros(p), fraisUc(d.profil()), fraisVersement(publics.lire())));
		return new Comparaison(saisi, nous, saisi.capital().subtract(nous.capital()).abs());
	}

	/**
	 * CU-708 : capital estimé avec les frais et les hypothèses de la banque, en gestion pilotée (encadré « Votre
	 * simulation » de la souscription) : ni les frais ni les rendements saisis par la personne.
	 */
	@Transactional(readOnly = true)
	public BigDecimal estimer(BigDecimal versementInitial, BigDecimal versementProgramme, Frequence frequence,
			Integer dureeAns, ProfilGestion profil) {
		exigerActive();
		ParametresSimulateurAv.Valeurs p = parametres.enVigueur();
		ParametresPublics.Vue vue = publics.lire();
		Demande d = new Demande(versementInitial, versementProgramme, frequence, dureeAns, profil, null,
				rendementFondsEuros(vue), p.rendementUcPct(profil), fraisFondsEuros(p), fraisUc(profil),
				fraisVersement(vue), false);
		valider(d, p);
		return resultat(d, new Frais(d.fraisFondsEurosPct(), d.fraisUcPct(), d.fraisVersementPct())).capital();
	}

	private Resultat resultat(Demande d, Frais frais) {
		FiscaliteAssuranceVie.Valeurs f = fiscalite.enVigueur();
		BigDecimal partPct = d.profil() == null ? d.partFondsEurosPct() : partFondsEuros(d.profil());
		var entree = new CalculAssuranceVie.Entree(d.versementInitial().doubleValue(), programme(d),
				d.frequence() == null ? Frequence.AUCUNE : d.frequence(), d.dureeAns(), fraction(partPct),
				fraction(d.rendementFondsEurosPct()), fraction(d.rendementUcPct()), fraction(frais.fondsEurosPct()),
				fraction(frais.ucPct()), fraction(frais.versementPct()), fraction(f.tauxPrelevementsSociauxPct()));
		Projection projection = CalculAssuranceVie.projeter(entree);
		double sansFrais = CalculAssuranceVie.projeter(entree.sansFrais()).capital();
		List<Annee> annees = projection.annees().stream()
				.map(a -> new Annee(a.annee(), arrondi(a.verse()), arrondi(a.capital() - a.verse()), arrondi(a.capital())))
				.toList();
		return new Resultat(arrondi(projection.verse()), arrondi(projection.investi()), arrondi(projection.capital()),
				arrondi(projection.capital() - projection.verse()), arrondi(sansFrais - projection.capital()), partPct,
				annees, sortie(projection, d.dureeAns(), Boolean.TRUE.equals(d.couple()), f));
	}

	/**
	 * AV-19 : impôt et prélèvements sociaux d'un rachat total à la fin de la durée (ancienneté = durée). CU-708 : les gains
	 * imposables se calculent sur les versements, frais sur versement compris (BOI-RPPM-RCM-20-10-20-50, I-A).
	 */
	static Sortie sortie(Projection projection, int dureeAns, boolean couple, FiscaliteAssuranceVie.Valeurs f) {
		double gains = projection.capital() - projection.verse();
		BigDecimal impot = arrondi(f.impot(gains, projection.verse(), dureeAns, couple));
		// Prélèvements sociaux des gains du contrat moins les intérêts du fonds en euros (nets), déjà soumis chaque année.
		// Sans frais sur versement : les gains en unités de compte, jamais plus que les gains du contrat.
		double gainsSoumis = Math.max(0, gains - Math.max(0, projection.gainsFondsEuros()));
		BigDecimal prelevements = arrondi(f.prelevementsSociaux(gainsSoumis));
		boolean avantReference = dureeAns < f.ancienneteAns();
		BigDecimal economie = avantReference
				? impot.subtract(arrondi(f.impot(gains, projection.verse(), f.ancienneteAns(), couple)))
				: null;
		return new Sortie(dureeAns, arrondi(projection.gainsFondsEuros()), arrondi(projection.gainsUc()),
				arrondi(projection.verse()).subtract(arrondi(projection.investi())), arrondi(gainsSoumis),
				avantReference ? null : f.abattement(couple), impot, prelevements,
				arrondi(projection.capital()).subtract(impot).subtract(prelevements),
				avantReference ? f.ancienneteAns() - dureeAns : null, economie);
	}

	private static void valider(Demande d, ParametresSimulateurAv.Valeurs p) {
		if (d == null) {
			throw new SimulationRefusee(Map.of(VERSEMENT_INITIAL, "Saisissez un versement initial."));
		}
		Map<String, String> champs = new LinkedHashMap<>();
		if (!montant(d.versementInitial()) || d.versementInitial().compareTo(p.versementInitialMin()) < 0) {
			champs.put(VERSEMENT_INITIAL, "Le versement initial doit être d'au moins " + euros(p.versementInitialMin()) + ".");
		} else if (d.versementInitial().compareTo(p.versementMax()) > 0) {
			champs.put(VERSEMENT_INITIAL, "Le versement initial ne doit pas dépasser " + euros(p.versementMax()) + ".");
		}
		boolean programme = d.frequence() != null && d.frequence() != Frequence.AUCUNE;
		if (programme && (!montant(d.versementProgramme()) || d.versementProgramme().signum() <= 0)) {
			champs.put("versementProgramme", "Saisissez un versement programmé supérieur à 0 €, ou choisissez « Aucune ».");
		} else if (programme && d.versementProgramme().compareTo(p.versementMax()) > 0) {
			champs.put("versementProgramme", "Le versement programmé ne doit pas dépasser " + euros(p.versementMax()) + ".");
		}
		if (d.dureeAns() == null || d.dureeAns() < p.dureeMinAns() || d.dureeAns() > p.dureeMaxAns()) {
			champs.put("dureeAns", "La durée doit être comprise entre " + p.dureeMinAns() + " et " + p.dureeMaxAns() + " ans.");
		}
		if (d.profil() == null && !taux(d.partFondsEurosPct(), CENT)) {
			champs.put("partFondsEurosPct", "La part en fonds en euros doit être comprise entre 0 et 100 %.");
		}
		limite(champs, "rendementFondsEurosPct", d.rendementFondsEurosPct(), p.rendementMaxPct(), false);
		limite(champs, "rendementUcPct", d.rendementUcPct(), p.rendementMaxPct(), false);
		limite(champs, "fraisFondsEurosPct", d.fraisFondsEurosPct(), p.fraisMaxPct(), true);
		limite(champs, "fraisUcPct", d.fraisUcPct(), p.fraisMaxPct(), true);
		limite(champs, "fraisVersementPct", d.fraisVersementPct(), p.fraisVersementMaxPct(), true);
		if (!champs.isEmpty()) {
			throw new SimulationRefusee(champs);
		}
	}

	/** Scénario 4, CU-708 : le message rappelle les limites (« Les frais doivent être compris entre 0 et 5 % »). */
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

	private static boolean montant(BigDecimal valeur) {
		return valeur != null && valeur.stripTrailingZeros().scale() <= 2;
	}

	private BigDecimal partFondsEuros(ProfilGestion profil) {
		return gestion.quotas().stream().filter(q -> q.getProfil() == profil).findFirst()
				.map(QuotaNonCoteAv::getPartFondsEurosPct)
				.orElseThrow(() -> new IllegalStateException("Part du fonds en euros absente : " + profil));
	}

	private BigDecimal fraisFondsEuros(ParametresSimulateurAv.Valeurs p) {
		BigDecimal tarif = tarifs.taux(Produit.AV, TypeFrais.FONDS_EUROS);
		return tarif == null ? p.fraisFondsEurosDefautPct() : tarif;
	}

	private static BigDecimal fraisVersement(ParametresPublics.Vue vue) {
		BigDecimal taux = vue.fraisEntreePct().get(Produit.AV);
		return taux == null ? BigDecimal.ZERO : taux;
	}

	/** Gestion libre : frais des unités de compte ; profil (gestion pilotée) : plus le surcoût de gestion pilotée. */
	private BigDecimal fraisUc(ProfilGestion profil) {
		Stream<TypeFrais> types = profil == null ? Stream.of(TypeFrais.UNITES_DE_COMPTE)
				: Stream.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.GESTION_PILOTEE);
		// shortcut: un taux non renseigné compte pour 0 ; ils le sont tous deux depuis V45 pour l'assurance vie.
		return types.map(t -> tarifs.taux(Produit.AV, t)).filter(Objects::nonNull).reduce(BigDecimal.ZERO,
				BigDecimal::add);
	}

	private static BigDecimal rendementFondsEuros(ParametresPublics.Vue vue) {
		BigDecimal taux = vue.fondsEurosAv().tauxBrutVisePct();
		return taux == null ? BigDecimal.ZERO : taux;
	}

	private static double programme(Demande d) {
		return d.frequence() == null || d.frequence() == Frequence.AUCUNE || d.versementProgramme() == null ? 0
				: d.versementProgramme().doubleValue();
	}

	private static double fraction(BigDecimal pourcentage) {
		return pourcentage.doubleValue() / POURCENT;
	}

	/** Estimation à l'euro près, arrondie une seule fois (934,498 € de frais → 934 €, pas 934,50 € puis 935 €). */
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
