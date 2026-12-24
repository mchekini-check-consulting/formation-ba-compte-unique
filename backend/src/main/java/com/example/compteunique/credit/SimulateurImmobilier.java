package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.Departements.Departement;
import com.example.compteunique.credit.FraisNotaire.Achat;
import com.example.compteunique.credit.FraisNotaire.Estimation;
import com.example.compteunique.credit.PretImmobilier.Budget;
import com.example.compteunique.credit.PretImmobilier.Offre;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-589 (CRE-16) : simuler un prêt immobilier. Ouvert aux visiteuses (rien n'est enregistré) et, dans l'espace, à la
 * cliente connectée : revenus et charges déclarés depuis moins de 12 mois (CU-363) préremplis, simulation enregistrée
 * avec les taux et frais utilisés. Les revenus et les charges ne sont ni enregistrés ici ni journalisés.
 */
@Service
@Loggable
public class SimulateurImmobilier {

	static final String INTERRUPTEUR = "simulateur-credit-immo";
	static final String INDISPONIBLE = "Le simulateur de prêt immobilier sera bientôt disponible.";
	static final String MONTANT = "Indiquez un montant en euros, de 0 € à 100 000 000 €";
	static final String PRIX = "Indiquez le prix du bien";
	static final String FRAIS_CONSTRUCTION = "Indiquez les frais de notaire";
	static final String DEPARTEMENT = "Choisissez un département dans la liste";
	static final String FRAIS_NON_ESTIMES = "Nous ne pouvons pas estimer les frais pour ce département. Saisissez le montant "
			+ "donné par votre notaire.";
	static final String FRAIS_NON_ESTIMES_NEUF = "Nous ne pouvons pas estimer les frais. Saisissez le montant donné par "
			+ "votre notaire.";
	static final String CHOIX = "Choisissez une réponse";
	static final String REVENUS = "Indiquez des revenus supérieurs à 0 €, ou laissez ce champ vide";
	static final String AUCUN_PRET = "Votre apport couvre tout votre projet : aucun prêt n'est nécessaire.";
	static final String LIMITES = "Le montant du prêt doit être compris entre 50 000 € et 1 500 000 €.";
	static final String DUREE = "Indiquez une durée en années entières, de 10 à 25 ans";
	static final String DUREE_MIN = "La durée doit être de 10 ans au moins";
	static final String DUREE_MAX = "La durée est limitée à 25 ans";
	static final String DUREE_DECALEE = "Cette durée demande un début de remboursement décalé, bientôt disponible.";
	static final String SAISIE_A_VERIFIER = "Vérifiez votre saisie.";
	static final String PLUS_LONGUE = " Une durée plus longue augmente le coût total.";
	static final List<String> MENTIONS = List.of("Simulation indicative, qui ne vaut pas offre de prêt.",
			"Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.");

	private static final String CHAMP_PRIX = "prix";
	private static final String CHAMP_TRAVAUX = "travaux";
	private static final String CHAMP_AGENCE = "fraisAgence";
	private static final String CHAMP_NOTAIRE = "fraisNotaire";
	private static final String CHAMP_DEPARTEMENT = "departement";
	private static final String CHAMP_TYPE = "typeBien";
	private static final String CHAMP_APPORT = "apport";
	private static final String CHAMP_DUREE = "dureeAns";
	private static final List<String> CHAMPS_DU_PRET = List.of(CHAMP_TYPE, CHAMP_PRIX, CHAMP_TRAVAUX, CHAMP_AGENCE,
			CHAMP_NOTAIRE, CHAMP_DEPARTEMENT, CHAMP_APPORT);

	/** Durée totale possible avec un début de remboursement décalé (norme du HCSF). */
	private static final int DUREE_DECALEE_MAX = 27;
	private static final BigDecimal MAXIMUM = new BigDecimal("100000000");
	private static final BigDecimal DIX = BigDecimal.TEN;

	private final CompteService comptes;
	private final Baremes baremes;
	private final FraisNotaire fraisNotaire;
	private final BudgetCliente budgets;
	private final SimulationImmobiliereRepository simulations;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;
	private final BigDecimal seuilPct;

	public SimulateurImmobilier(CompteService comptes, Baremes baremes, FraisNotaire fraisNotaire, BudgetCliente budgets,
			SimulationImmobiliereRepository simulations, DateMetier dateMetier, Fonctionnalites fonctionnalites,
			@Value("${app.credit.seuil-endettement}") BigDecimal seuilPct) {
		this.comptes = comptes;
		this.baremes = baremes;
		this.fraisNotaire = fraisNotaire;
		this.budgets = budgets;
		this.simulations = simulations;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
		this.seuilPct = seuilPct;
	}

	public enum TypeBien {
		ANCIEN, NEUF, CONSTRUCTION
	}

	public enum UsageBien {
		RESIDENCE_PRINCIPALE, RESIDENCE_SECONDAIRE, LOCATION
	}

	/** Nature du montant mensuel de logement : loyer actuel, prêt immobilier gardé, ou prêt qui sera soldé. */
	public enum NatureLogement {
		LOYER, PRET_GARDE, PRET_SOLDE
	}

	/** CU-590 : ce qui protège la banque si le prêt n'est pas remboursé. */
	public enum Garantie {
		CAUTION, HYPOTHEQUE
	}

	public enum OrigineFrais {
		ESTIMES, SAISIS
	}

	/**
	 * Projet à financer. fraisNotaire vide : ils sont estimés. departement : logement ancien seulement.
	 * proprietaireRecent : réponse sur les 2 dernières années, vide sans réponse, jamais enregistrée.
	 */
	public record Projet(TypeBien typeBien, UsageBien usage, BigDecimal prix, BigDecimal travaux, BigDecimal fraisAgence,
			BigDecimal fraisNotaire, String departement, Boolean proprietaireRecent, BigDecimal apport) {

		BigDecimal coutTotal() {
			return prix.add(travaux).add(fraisAgence).add(fraisNotaire);
		}

		boolean ancienSansTravaux() {
			return typeBien == TypeBien.ANCIEN && travaux.signum() == 0;
		}

		Achat achat() {
			return new Achat(typeBien, usage, prix, departement, proprietaireRecent);
		}

		/**
		 * Règle des 10 % de travaux, sur le coût total (prix + travaux + frais), écrite seulement ici : à confirmer par la
		 * conformité (PO, 23/12/2026).
		 */
		boolean debutDecalePossible() {
			return typeBien != TypeBien.ANCIEN || travaux.multiply(DIX).compareTo(coutTotal()) >= 0;
		}

	}

	/** Montants mensuels, tous facultatifs. */
	public record Charges(BigDecimal revenus, BigDecimal creditsGardes, BigDecimal logement, NatureLogement nature) {
	}

	/** Durée en nombre décimal : une durée non entière est refusée, jamais arrondie. garantie vide : caution. */
	public record Demande(Projet projet, BigDecimal dureeAns, Charges charges, Garantie garantie) {
	}

	/** Déclaration CU-363 de moins de 12 mois ; logement : « loyer ou crédit immobilier », sans distinction. */
	public record Declaration(BigDecimal revenus, BigDecimal creditsGardes, BigDecimal logement) {
	}

	public record TauxDuree(String durees, BigDecimal tauxPct) {
	}

	public record Hypotheses(List<TauxDuree> taux, BigDecimal tauxAssurancePct, BigDecimal fraisDossier,
			BigDecimal garantiePct, BigDecimal cautionPartRenduePct, BigDecimal hypothequeAncienSansTravauxPct,
			BigDecimal hypothequeAutresCasPct, BigDecimal seuilEffortPct, List<String> mentions,
			List<Departement> departements, Declaration declaration) {
	}

	/** CU-590 : une garantie de la comparaison, pour le même prêt ; proposee : TAEG sous le taux d'usure ou égal. */
	public record GarantieComparee(Garantie garantie, BigDecimal cout, BigDecimal partRendue, BigDecimal taegPct,
			boolean proposee) {
	}

	/**
	 * tauxEffortPct vide : « À calculer ». alerteEffort : message affiché au-delà du seuil, sinon vide. estimation vide :
	 * frais de notaire saisis par la cliente. aPrevoir : apport, frais de dossier et garantie, hors du prêt.
	 */
	public record Resultat(BigDecimal montant, int dureeAns, BigDecimal mensualite, BigDecimal assuranceMensuelle,
			BigDecimal taegPct, BigDecimal tauxUsurePct, BigDecimal coutTotal, BigDecimal coutInterets,
			BigDecimal coutAssurance, BigDecimal fraisDossier, BigDecimal fraisGarantie, BigDecimal tauxNominalPct,
			BigDecimal tauxAssurancePct, BigDecimal tauxEffortPct, BigDecimal seuilEffortPct, String alerteEffort,
			BigDecimal fraisNotaire, Estimation estimation, Garantie garantie, List<GarantieComparee> garanties,
			BigDecimal aPrevoir) {
	}

	/** Saisie refusée (un message par champ), ou prêt non proposé (aucun champ). */
	public static class SimulationImmoRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final Map<String, String> champs;

		SimulationImmoRefusee(String message, Map<String, String> champs) {
			super(message);
			this.champs = champs;
		}

		public Map<String, String> getChamps() {
			return champs;
		}

	}

	@Transactional
	public Hypotheses hypotheses() {
		return hypotheses(null);
	}

	@Transactional
	public Hypotheses hypothesesDeLaCliente(String jetonSession) {
		exigerActive();
		return hypotheses(budgets.budget(cliente(jetonSession))
				.map(b -> new Declaration(b.revenusNets(), b.creditsEnCours(), b.loyerOuCreditImmobilier())).orElse(null));
	}

	/** CU-590 : détail affiché pendant la saisie, visiteuse et cliente ; rien n'est enregistré. */
	@Transactional
	public Estimation estimerFraisNotaire(Achat achat) {
		exigerActive();
		Map<String, String> champs = new LinkedHashMap<>();
		Achat recu = achat == null ? new Achat(null, null, null, null, null) : achat;
		exiger(champs, CHAMP_TYPE, recu.typeBien() != null && recu.typeBien() != TypeBien.CONSTRUCTION, CHOIX);
		exiger(champs, CHAMP_PRIX, recu.prix() != null && recu.prix().signum() > 0, PRIX);
		exiger(champs, CHAMP_PRIX, valide(recu.prix()), MONTANT);
		exiger(champs, CHAMP_DEPARTEMENT, recu.typeBien() != TypeBien.ANCIEN || existe(recu.departement()), DEPARTEMENT);
		if (!champs.isEmpty()) {
			throw new SimulationImmoRefusee(SAISIE_A_VERIFIER, champs);
		}
		return fraisNotaire.estimer(recu)
				.orElseThrow(() -> new SimulationImmoRefusee(nonEstimes(recu.typeBien()), Map.of()));
	}

	/** Visiteuse : calcul seul, rien en base. */
	@Transactional
	public Resultat simuler(Demande demande) {
		exigerActive();
		return calculer(demande).resultat();
	}

	/** Cliente connectée : la simulation est enregistrée. */
	@Transactional
	@LogMetier(message = "simulation de prêt immobilier calculée", messageEchec = "simulation de prêt immobilier refusée")
	public Resultat simulerPourLaCliente(String jetonSession, Demande demande) {
		exigerActive();
		UUID cliente = cliente(jetonSession);
		Calcul calcul = calculer(demande);
		OffsetDateTime maintenant = dateMetier.maintenant().toOffsetDateTime();
		simulations.save(new SimulationImmobiliere(cliente, calcul.projet(), calcul.resultat(), maintenant));
		return calcul.resultat();
	}

	private Hypotheses hypotheses(Declaration declaration) {
		exigerActive();
		Map<TypeBareme, BigDecimal> valeurs = baremes.exiger(PretImmobilier.TYPES);
		return new Hypotheses(
				List.of(new TauxDuree("de 10 à 15 ans", valeurs.get(TypeBareme.TAUX_IMMO_10_A_15_ANS)),
						new TauxDuree("plus de 15 ans, jusqu'à 20 ans", valeurs.get(TypeBareme.TAUX_IMMO_15_A_20_ANS)),
						new TauxDuree("plus de 20 ans, jusqu'à 25 ans", valeurs.get(TypeBareme.TAUX_IMMO_20_A_25_ANS))),
				valeurs.get(TypeBareme.ASSURANCE_IMMO), valeurs.get(TypeBareme.FRAIS_DOSSIER_IMMO),
				valeurs.get(TypeBareme.GARANTIE_IMMO), valeurs.get(TypeBareme.CAUTION_PART_RENDUE),
				valeurs.get(TypeBareme.HYPOTHEQUE_ANCIEN_SANS_TRAVAUX), valeurs.get(TypeBareme.HYPOTHEQUE_AUTRES_CAS), seuilPct,
				MENTIONS, Departements.TOUS, declaration);
	}

	private record Calcul(Projet projet, Resultat resultat) {
	}

	private Calcul calculer(Demande demande) {
		Map<TypeBareme, BigDecimal> valeurs = baremes.exiger(PretImmobilier.TYPES);
		Controle valide = valider(demande);
		Projet projet = valide.projet();
		BigDecimal montant = valide.montant();
		Garantie garantie = demande.garantie() == null ? Garantie.CAUTION : demande.garantie();
		PretImmobilier prets = new PretImmobilier(valeurs, garantie, projet.ancienSansTravaux());
		Offre offre = prets.calculer(montant, demande.dureeAns().intValueExact());
		if (!offre.proposee()) {
			throw new SimulationImmoRefusee(nonPropose(prets, offre, garantie), Map.of());
		}
		Budget budget = budget(demande);
		boolean depasse = budget != null && budget.depasse(offre);
		var calcul = offre.calcul();
		return new Calcul(projet, new Resultat(montant, offre.dureeAns(), calcul.mensualite(), calcul.assuranceMensuelle(), calcul.taegPct(),
				offre.tauxUsurePct(), calcul.coutTotal(), offre.coutInterets(), offre.coutAssurance(), offre.fraisDossier(),
				offre.fraisGarantie(), offre.tauxNominalPct(), offre.tauxAssurancePct(),
				budget == null ? null : budget.effort(offre), seuilPct, depasse ? alerteEffort(prets, offre, budget) : null,
				projet.fraisNotaire(), valide.estimation(), garantie,
				Arrays.stream(Garantie.values()).map(g -> comparer(prets.avec(g), g, offre)).toList(),
				projet.apport().add(offre.fraisDossier()).add(offre.fraisGarantie())));
	}

	private static GarantieComparee comparer(PretImmobilier prets, Garantie garantie, Offre choisie) {
		Offre offre = prets.calculer(choisie.montant(), choisie.dureeAns());
		return new GarantieComparee(garantie, offre.fraisGarantie(), prets.partRendue(offre.montant()),
				offre.calcul().taegPct(), offre.proposee());
	}

	/**
	 * Jamais d'apport plus faible suggéré : cela pousse à emprunter plus (PO, 23/12/2026). Si l'autre garantie passe sous
	 * le taux d'usure, le message l'indique, sans la recommander (PO, 24/12/2026).
	 */
	private static String nonPropose(PretImmobilier prets, Offre offre, Garantie garantie) {
		Garantie autreGarantie = garantie == Garantie.CAUTION ? Garantie.HYPOTHEQUE : Garantie.CAUTION;
		Offre autre = prets.avec(autreGarantie).calculer(offre.montant(), offre.dureeAns());
		String avec = autre.proposee() ? " avec " + enTexte(garantie) : "";
		String constat = "Ce prêt ne peut pas être proposé" + avec + " : son TAEG ("
				+ TauxUsure.libelle(offre.calcul().taegPct()) + ") dépasse le taux d'usure ("
				+ TauxUsure.libelle(offre.tauxUsurePct()) + "). ";
		if (autre.proposee()) {
			boolean egal = autre.calcul().taegPct().compareTo(autre.tauxUsurePct()) == 0;
			constat += "Avec " + enTexte(autreGarantie) + ", son TAEG serait de "
					+ TauxUsure.libelle(autre.calcul().taegPct()) + ", " + (egal ? "égal au" : "sous le") + " taux d'usure. ";
		}
		List<Integer> durees = prets.dureesPossibles(offre.montant());
		if (durees.isEmpty()) {
			return constat + "Aucune durée ne permet de proposer ce prêt aujourd'hui" + avec + ".";
		}
		return constat + "Durées possibles pour ce montant" + avec + " : " + PretImmobilier.enTexte(durees) + "."
				+ (durees.getLast() > offre.dureeAns() ? PLUS_LONGUE : "");
	}

	private static String enTexte(Garantie garantie) {
		return garantie == Garantie.CAUTION ? "une caution" : "une hypothèque";
	}

	private String alerteEffort(PretImmobilier prets, Offre offre, Budget budget) {
		String seuil = seuilPct.stripTrailingZeros().toPlainString().replace('.', ',') + " %";
		List<Integer> durees = prets.dureesPourLeSeuil(offre, budget);
		BigDecimal apport = prets.apportPourLeSeuil(offre, budget);
		String constat = "Votre taux d'effort dépasse " + seuil + ".";
		if (durees.isEmpty() && apport == null) {
			return constat;
		}
		String duree = "allonger la durée (" + PretImmobilier.enTexte(durees) + ")";
		String enPlus = apport == null ? "" : "augmenter votre apport de " + milliers(apport);
		String solutions = durees.isEmpty() ? enPlus : duree + (apport == null ? "" : " ou " + enPlus);
		return constat + " Pour revenir à " + seuil + " ou moins, vous pouvez " + solutions + "."
				+ (durees.isEmpty() ? "" : PLUS_LONGUE);
	}

	/**
	 * Null sans revenus, ou si la nature d'un montant de logement n'est pas précisée : le taux d'effort reste à calculer.
	 * Loyer : compté sauf pour une résidence principale ; prêt gardé : toujours compté ; prêt soldé : jamais.
	 */
	private Budget budget(Demande demande) {
		Charges c = demande.charges();
		if (c == null || c.revenus() == null) {
			return null;
		}
		BigDecimal logement = zero(c.logement());
		if (logement.signum() > 0 && c.nature() == null) {
			return null;
		}
		boolean compte = c.nature() == NatureLogement.PRET_GARDE
				|| c.nature() == NatureLogement.LOYER && demande.projet().usage() != UsageBien.RESIDENCE_PRINCIPALE;
		return new Budget(c.revenus(), zero(c.creditsGardes()).add(compte ? logement : BigDecimal.ZERO), seuilPct);
	}

	/**
	 * Un message par champ refusé ; projet complet (frais de notaire saisis ou estimés) et montant du prêt, vides si un
	 * montant du projet est refusé.
	 */
	record Controle(Map<String, String> champs, Projet projet, Estimation estimation, BigDecimal montant) {
	}

	private Controle valider(Demande demande) {
		Controle controle = controler(demande);
		if (!controle.champs().isEmpty()) {
			throw new SimulationImmoRefusee(SAISIE_A_VERIFIER, controle.champs());
		}
		return controle;
	}

	/** Règles de saisie, communes au simulateur et au dossier (CU-600). */
	Controle controler(Demande demande) {
		Map<String, String> champs = new LinkedHashMap<>();
		Demande recue = demande == null ? new Demande(null, null, null, null) : demande;
		Projet saisi = recue.projet() == null ? new Projet(null, null, null, null, null, null, null, null, null)
				: recue.projet();
		exiger(champs, CHAMP_TYPE, saisi.typeBien() != null, CHOIX);
		exiger(champs, "usage", saisi.usage() != null, CHOIX);
		exiger(champs, CHAMP_PRIX, saisi.prix() != null && saisi.prix().signum() > 0, PRIX);
		exiger(champs, CHAMP_PRIX, valide(saisi.prix()), MONTANT);
		exiger(champs, CHAMP_TRAVAUX, valide(saisi.travaux()), MONTANT);
		exiger(champs, CHAMP_AGENCE, valide(saisi.fraisAgence()), MONTANT);
		exiger(champs, CHAMP_NOTAIRE, valide(saisi.fraisNotaire()), MONTANT);
		validerDepartement(champs, saisi);
		exiger(champs, CHAMP_APPORT, valide(saisi.apport()), MONTANT);
		validerCharges(champs, recue.charges());
		Estimation estimation = estimer(champs, saisi);
		// Vide si un montant du projet est refusé : le prêt n'est pas calculable.
		Projet projet = Collections.disjoint(champs.keySet(), CHAMPS_DU_PRET) ? complet(saisi, estimation) : null;
		validerDuree(champs, recue.dureeAns(), debutDecalePossible(saisi, projet));
		if (projet == null) {
			return new Controle(champs, null, null, null);
		}
		BigDecimal montant = projet.coutTotal().subtract(projet.apport()).setScale(2, RoundingMode.UNNECESSARY);
		validerMontant(champs, montant);
		return new Controle(champs, projet, estimation, montant);
	}

	/** Obligatoire pour estimer les frais d'un logement ancien ; facultatif si la cliente saisit leur montant. */
	private static void validerDepartement(Map<String, String> champs, Projet saisi) {
		if (saisi.typeBien() == TypeBien.ANCIEN && (saisi.fraisNotaire() == null || saisi.departement() != null)) {
			exiger(champs, CHAMP_DEPARTEMENT, existe(saisi.departement()), DEPARTEMENT);
		}
	}

	/** Null si les frais sont saisis, ou si le projet ne permet pas de les estimer (l'erreur est sous son champ). */
	private Estimation estimer(Map<String, String> champs, Projet saisi) {
		if (saisi.fraisNotaire() != null || champs.containsKey(CHAMP_TYPE) || champs.containsKey(CHAMP_PRIX)
				|| champs.containsKey(CHAMP_DEPARTEMENT)) {
			return null;
		}
		if (saisi.typeBien() == TypeBien.CONSTRUCTION) {
			champs.put(CHAMP_NOTAIRE, FRAIS_CONSTRUCTION);
			return null;
		}
		Optional<Estimation> estimation = fraisNotaire.estimer(saisi.achat());
		if (estimation.isEmpty()) {
			champs.put(CHAMP_NOTAIRE, nonEstimes(saisi.typeBien()));
		}
		return estimation.orElse(null);
	}

	private static String nonEstimes(TypeBien typeBien) {
		return typeBien == TypeBien.ANCIEN ? FRAIS_NON_ESTIMES : FRAIS_NON_ESTIMES_NEUF;
	}

	static boolean existe(String departement) {
		return departement != null && Departements.existe(departement);
	}

	/** Pour un bien ancien, il faut connaître les montants (règle des 10 % de travaux). */
	private static boolean debutDecalePossible(Projet saisi, Projet projet) {
		if (projet == null) {
			return saisi.typeBien() == TypeBien.NEUF || saisi.typeBien() == TypeBien.CONSTRUCTION;
		}
		return saisi.typeBien() != null && projet.debutDecalePossible();
	}

	private static void validerMontant(Map<String, String> champs, BigDecimal montant) {
		if (montant.signum() <= 0) {
			champs.put(CHAMP_APPORT, AUCUN_PRET);
		} else if (montant.compareTo(PretImmobilier.MONTANT_MIN) < 0
				|| montant.compareTo(PretImmobilier.MONTANT_MAX) > 0) {
			champs.put("montant", LIMITES);
		}
	}

	private static void validerCharges(Map<String, String> champs, Charges charges) {
		if (charges == null) {
			return;
		}
		exiger(champs, "revenus", charges.revenus() == null || charges.revenus().signum() > 0, REVENUS);
		exiger(champs, "revenus", valide(charges.revenus()), MONTANT);
		exiger(champs, "creditsGardes", valide(charges.creditsGardes()), MONTANT);
		exiger(champs, "logement", valide(charges.logement()), MONTANT);
	}

	private static void validerDuree(Map<String, String> champs, BigDecimal duree, boolean decalable) {
		if (duree == null || duree.signum() <= 0 || duree.stripTrailingZeros().scale() > 0) {
			champs.put(CHAMP_DUREE, DUREE);
		} else if (duree.compareTo(BigDecimal.valueOf(PretImmobilier.DUREE_MIN)) < 0) {
			champs.put(CHAMP_DUREE, DUREE_MIN);
		} else if (duree.compareTo(BigDecimal.valueOf(PretImmobilier.DUREE_MAX)) > 0) {
			champs.put(CHAMP_DUREE, decalable && duree.compareTo(BigDecimal.valueOf(DUREE_DECALEE_MAX)) <= 0
					? DUREE_DECALEE : DUREE_MAX);
		}
	}

	static void exiger(Map<String, String> champs, String champ, boolean correct, String message) {
		if (!correct) {
			champs.putIfAbsent(champ, message);
		}
	}

	/** Vide accepté (champ facultatif) ; sinon de 0 € à 100 000 000 €, deux décimales au plus. */
	static boolean valide(BigDecimal montant) {
		return montant == null || montant.signum() >= 0 && montant.compareTo(MAXIMUM) <= 0
				&& montant.stripTrailingZeros().scale() <= 2;
	}

	/** Travaux, frais d'agence et apport vides : 0 €. */
	private static Projet complet(Projet p, Estimation estimation) {
		return new Projet(p.typeBien(), p.usage(), p.prix(), zero(p.travaux()), zero(p.fraisAgence()),
				estimation == null ? p.fraisNotaire() : estimation.total(), p.departement(), p.proprietaireRecent(),
				zero(p.apport()));
	}

	private static BigDecimal zero(BigDecimal montant) {
		return montant == null ? BigDecimal.ZERO : montant;
	}

	/** « 13 000 € ». */
	private static String milliers(BigDecimal montant) {
		return montant.toBigInteger().toString().replaceAll("\\B(?=(\\d{3})+(?!\\d))", " ") + " €";
	}

	private UUID cliente(String jetonSession) {
		return comptes.compteCourant(jetonSession).getCustomerId();
	}

	void exigerActive() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

}
