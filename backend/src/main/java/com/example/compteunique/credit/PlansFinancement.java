package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.FinancementDossier.Calcul;
import com.example.compteunique.credit.PlanFinancement.Contenu;
import com.example.compteunique.credit.PretImmobilier.Financement;
import com.example.compteunique.credit.SituationsDeclarees.VueEpargne;
import com.example.compteunique.credit.SituationsDeclarees.VueSituation;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.patrimoine.TypeProduit;

/**
 * CU-605 : plan de financement du dossier immobilier, calculé par {@link FinancementDossier}. Il s'ouvre après la première confirmation ; confirmation à refaire ou compte clôturé : lecture seulement. Le taux
 * d'effort n'est jamais enregistré : il est recalculé avec la situation déclarée.
 */
@Service
@Loggable
public class PlansFinancement {

	static final String A_CONFIRMER = "Confirmez d'abord vos informations à l'étape « Récapitulatif ».";
	static final String CONFIRMATION_A_REFAIRE = "Votre projet ou votre situation a changé : votre confirmation est à refaire. "
			+ "Votre plan reste visible, mais vous ne pouvez ni le changer ni le valider pour le moment.";
	static final String JOUR = "Choisissez le jour de prélèvement : le 5, le 10 ou le 15";
	static final String DECALAGE_IMPOSSIBLE = "Un début décalé n'est pas possible pour ce projet";
	static final String AFFICHAGE_DEPASSE = "Les taux ont changé pendant votre visite. Votre plan est recalculé : vérifiez-le "
			+ "avant de le valider.";
	static final String TOUTE_EPARGNE = "Vous utilisez toute votre épargne pour ce projet. Gardez si possible une réserve pour "
			+ "les imprévus.";

	private static final String ETUDIERA = " Vous pouvez valider ce plan. La banque étudiera votre dossier.";
	private static final Set<Integer> DECALAGES = Set.of(0, 6, 12, 18, 24);
	private static final Set<Integer> JOURS = Set.of(5, 10, 15);
	private static final int ECART_COMPARAISON = 5;

	private final DossiersImmobiliers dossiers;
	private final PlanFinancementRepository plans;
	private final SituationsDeclarees situations;
	private final FinancementDossier financement;
	private final DateMetier dateMetier;

	public PlansFinancement(DossiersImmobiliers dossiers, PlanFinancementRepository plans, SituationsDeclarees situations,
			FinancementDossier financement, DateMetier dateMetier) {
		this.dossiers = dossiers;
		this.plans = plans;
		this.situations = situations;
		this.financement = financement;
		this.dateMetier = dateMetier;
	}

	/** jourPrelevement peut rester vide jusqu'à la validation. */
	public record Choix(Long version, BigDecimal dureeAns, Integer decalageMois, Integer jourPrelevement) {
	}

	/** Montants affichés à la cliente : elle ne valide jamais un plan recalculé sans qu'elle l'ait vu. */
	public record Validation(Long version, BigDecimal mensualite, BigDecimal coutTotal, BigDecimal taegPct) {
	}

	public record Comparaison(int dureeAns, BigDecimal mensualitePendant, BigDecimal mensualite, BigDecimal coutTotal,
			BigDecimal taegPct, boolean choisie, boolean depasseUsure) {
	}

	/** cout : ce que le décalage ajoute au coût total ; tauxPlusEleve : le taux du prêt monte avec la durée totale. */
	public record EffetDecalage(BigDecimal cout, boolean tauxPlusEleve) {
	}

	/** aRevalider : raisons, vide si le plan est toujours « Validé ». */
	public record PlanValide(OffsetDateTime le, Contenu contenu, List<String> aRevalider) {
	}

	/**
	 * lecture : raison si le plan ne peut être ni changé ni validé. plan : aux taux du jour, vide si indisponible explique
	 * pourquoi il n'est pas calculé. decalageRetire : décalage choisi que le projet ne permet plus, 0 sinon. tauxEffortPct :
	 * avec la mensualité la plus élevée du plan du jour, ou du plan validé sans taux du jour ; vide, « À calculer ».
	 */
	public record VuePlan(String lecture, Contenu plan, String indisponible, boolean decalagePossible, int decalageRetire,
			EffetDecalage effetDecalage, List<Comparaison> durees, BigDecimal tauxEffortPct, String effortACalculer,
			String messageEffort, String messageUsure, String messageEpargne, PlanValide valide) {
	}

	public record EnsemblePlan(DossiersImmobiliers.Vue dossier, VuePlan plan) {
	}

	/** banque : lue avant, hors de cette transaction ({@link BanqueCliente}). */
	@Transactional
	public EnsemblePlan consulter(String jetonSession, long id, Banque banque) {
		Compte compte = dossiers.compte(jetonSession);
		DossierImmobilier d = dossiers.lire(compte, id);
		if (d.getConfirmeLe() == null) {
			throw refus(A_CONFIRMER);
		}
		return ensemble(d, compte, banque);
	}

	/** La durée est celle du dossier : l'étape 3 et le récapitulatif la suivent, sans nouvelle confirmation. */
	@Transactional
	@LogMetier(message = "plan de financement mis à jour", messageEchec = "mise à jour du plan de financement refusée")
	public EnsemblePlan choisir(String jetonSession, long id, Choix choix, Banque banque) {
		Compte compte = dossiers.compteActif(jetonSession);
		DossierImmobilier d = modifiable(compte, id, choix.version());
		Calcul calcul = calculer(d);
		if (calcul.contenu() == null) {
			throw refus(calcul.indisponible());
		}
		Map<String, String> champs = new LinkedHashMap<>();
		BigDecimal duree = choix.dureeAns();
		SimulateurImmobilier.exiger(champs, "dureeAns", duree != null && duree.stripTrailingZeros().scale() <= 0
				&& duree.compareTo(BigDecimal.valueOf(PretImmobilier.DUREE_MIN)) >= 0
				&& duree.compareTo(BigDecimal.valueOf(PretImmobilier.DUREE_MAX)) <= 0, SimulateurImmobilier.DUREE);
		Integer decalage = choix.decalageMois();
		SimulateurImmobilier.exiger(champs, "decalageMois", decalage != null && DECALAGES.contains(decalage),
				SimulateurImmobilier.CHOIX);
		SimulateurImmobilier.exiger(champs, "decalageMois", calcul.decalagePossible() || Objects.equals(decalage, 0),
				DECALAGE_IMPOSSIBLE);
		Integer jour = choix.jourPrelevement();
		SimulateurImmobilier.exiger(champs, "jourPrelevement", jour == null || JOURS.contains(jour), JOUR);
		DossiersImmobiliers.refuserSi(champs);
		d.planifier(duree.intValueExact(), decalage, jour, maintenant());
		return ensemble(d, compte, banque);
	}

	@Transactional
	@LogMetier(message = "plan de financement validé", messageEchec = "validation du plan de financement refusée")
	public EnsemblePlan valider(String jetonSession, long id, Validation affiche, Banque banque) {
		Compte compte = dossiers.compteActif(jetonSession);
		DossierImmobilier d = modifiable(compte, id, affiche.version());
		Calcul calcul = calculer(d);
		Contenu plan = calcul.contenu();
		if (plan == null) {
			throw refus(calcul.indisponible());
		}
		DossiersImmobiliers.refuserSi(plan.jourPrelevement() == null ? Map.of("jourPrelevement", JOUR) : Map.of());
		if (!plan.memesMontants(affiche.mensualite(), affiche.coutTotal(), affiche.taegPct())) {
			throw refus(AFFICHAGE_DEPASSE);
		}
		OffsetDateTime maintenant = maintenant();
		plans.save(new PlanFinancement(id, plan, maintenant));
		d.modifierLePlan(maintenant);
		return ensemble(d, compte, banque);
	}

	private DossierImmobilier modifiable(Compte compte, long id, Long version) {
		DossierImmobilier d = dossiers.modifiable(compte, id, version);
		if (!d.estConfirme(situations.version(d.getCustomerId()))) {
			throw refus(d.getConfirmeLe() == null ? A_CONFIRMER : CONFIRMATION_A_REFAIRE);
		}
		return d;
	}

	private EnsemblePlan ensemble(DossierImmobilier d, Compte compte, Banque banque) {
		Calcul calcul = calculer(d);
		Contenu plan = calcul.contenu();
		PlanFinancement enregistre = financement.valide(d).orElse(null);
		VueSituation situation = dossiers.situation(d, banque);
		BigDecimal effort = situation.calcul().tauxEffortPct();
		return new EnsemblePlan(dossiers.vue(d, compte),
				new VuePlan(lecture(d, compte), plan, calcul.indisponible(), calcul.decalagePossible(),
						plan == null || calcul.decalagePossible() ? 0 : d.getDecalageMois(), effetDecalage(calcul), comparer(calcul),
						effort, situation.aCalculer(), messageEffort(effort, situation.seuilPct()), messageUsure(plan),
						messageEpargne(situation), enregistre == null ? null
								: new PlanValide(DateMetier.heureDeParis(enregistre.getValideLe()), enregistre.getContenu(),
										FinancementDossier.planARevalider(d, calcul, enregistre.getContenu()))));
	}

	private Calcul calculer(DossierImmobilier d) {
		return financement.calculer(d, dossiers.montant(d));
	}

	private String lecture(DossierImmobilier d, Compte compte) {
		if (!compte.isActif()) {
			return DossiersImmobiliers.COMPTE_REQUIS;
		}
		return d.estConfirme(situations.version(d.getCustomerId())) ? null : CONFIRMATION_A_REFAIRE;
	}

	private static EffetDecalage effetDecalage(Calcul calcul) {
		Contenu plan = calcul.contenu();
		if (plan == null || plan.decalageMois() == 0) {
			return null;
		}
		Financement sans = calcul.prets().financer(plan.montant(), plan.dureeAns(), 0);
		return new EffetDecalage(plan.coutTotal().subtract(sans.calcul().coutTotal()),
				plan.tauxNominalPct().compareTo(sans.tauxNominalPct()) > 0);
	}

	/** La durée choisie, 5 ans de moins et 5 ans de plus, ramenées entre 10 et 25 ans, avec le décalage choisi. */
	private static List<Comparaison> comparer(Calcul calcul) {
		Contenu plan = calcul.contenu();
		if (plan == null) {
			return List.of();
		}
		int duree = plan.dureeAns();
		return Stream.of(Math.max(PretImmobilier.DUREE_MIN, duree - ECART_COMPARAISON), duree,
				Math.min(PretImmobilier.DUREE_MAX, duree + ECART_COMPARAISON)).distinct()
				.map(ans -> calcul.prets().financer(plan.montant(), ans, plan.decalageMois()))
				.map(f -> new Comparaison(f.dureeAns(), f.mensualitePendant(), f.calcul().mensualite(), f.calcul().coutTotal(),
						f.calcul().taegPct(), f.dureeAns() == duree, f.depasseUsure()))
				.toList();
	}

	/** À 35 % exactement, aucun message. */
	private static String messageEffort(BigDecimal effort, BigDecimal seuil) {
		return effort == null || effort.compareTo(seuil) <= 0 ? null
				: "Votre taux d'effort (" + TauxUsure.libelle(effort) + ") dépasse " + TauxUsure.libelle(seuil)
						+ ", le repère utilisé par les banques." + ETUDIERA;
	}

	static String messageUsure(Contenu plan) {
		return plan == null || !plan.depasseUsure() ? null
				: "Le TAEG estimé de ce prêt (" + TauxUsure.libelle(plan.taegPct())
						+ ") dépasse le taux maximum autorisé, appelé taux d'usure (" + TauxUsure.libelle(plan.tauxUsurePct()) + ")."
						+ ETUDIERA;
	}

	/**
	 * S'il ne reste aucune épargne et si de l'argent sert au projet. Le compte courant n'est pas une réserve : il compte
	 * seulement dans l'argent utilisé (PO, 25/12/2026). Un compte non lu : aucun message.
	 */
	private static String messageEpargne(VueSituation situation) {
		VueEpargne e = situation.epargne();
		if (situation.messageComptes() != null) {
			return null;
		}
		boolean utilise = Stream.concat(e.epargnes().stream().map(SituationsDeclarees.SaisieEpargne::utilise),
				e.comptes().stream().map(SituationsDeclarees.VueCompte::utilise)).anyMatch(m -> m.signum() > 0);
		boolean reste = e.epargnes().stream().anyMatch(x -> x.montant().compareTo(x.utilise()) > 0)
				|| e.comptes().stream().filter(x -> x.type() != TypeProduit.COMPTE_COURANT)
						.anyMatch(x -> x.solde().compareTo(x.utilise()) > 0);
		return utilise && !reste ? TOUTE_EPARGNE : null;
	}

	private static DemandeRefusee refus(String message) {
		return new DemandeRefusee(HttpStatus.CONFLICT, message);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
