package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-355 : simuler un crédit à la consommation depuis la rubrique Simulateurs (cliente connectée). Montant de 200 € à
 * 75 000 €, durée de plus de 3 mois et de 84 mois au plus (BA, 14/12/2026). Chaque simulation est enregistrée ; une
 * simulation recalculée est une nouvelle simulation, dont la fiche d'information (CU-357) devra être lue.
 */
@Service
@Loggable
public class SimulateurCredit {

	static final String INTERRUPTEUR = "simulateur-credit";
	static final String INDISPONIBLE = "Le simulateur de crédit sera bientôt disponible.";
	static final String MONTANT = "Le montant doit être compris entre 200 € et 75 000 €";
	static final String DUREE_MIN = "La durée doit être supérieure à 3 mois";
	static final String DUREE_MAX = "La durée ne doit pas dépasser 84 mois";
	static final BigDecimal MONTANT_MIN = new BigDecimal("200");
	static final BigDecimal MONTANT_MAX = new BigDecimal("75000");
	static final int DUREE_MIN_EXCLUE = 3;
	static final int DUREE_MAXIMUM = 84;
	static final String INDICATIF = "Résultat indicatif, qui ne vaut pas offre de prêt. L'assurance emprunteur est "
			+ "incluse dans le TAEG. La décision dépend de votre capacité de remboursement.";

	private final CompteService comptes;
	private final TauxCredit taux;
	private final TauxUsure usure;
	private final BudgetCliente budgets;
	private final SimulationCreditRepository simulations;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;
	private final BigDecimal seuilEndettementPct;

	@SuppressWarnings("java:S107")
	public SimulateurCredit(CompteService comptes, TauxCredit taux, TauxUsure usure, BudgetCliente budgets,
			SimulationCreditRepository simulations, DateMetier dateMetier, Fonctionnalites fonctionnalites,
			@Value("${app.credit.seuil-endettement}") BigDecimal seuilEndettementPct) {
		this.comptes = comptes;
		this.taux = taux;
		this.usure = usure;
		this.budgets = budgets;
		this.simulations = simulations;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
		this.seuilEndettementPct = seuilEndettementPct;
	}

	public record Demande(BigDecimal montant, Integer dureeMois) {
	}

	/** Hypothèses affichées avant la simulation. */
	public record Conditions(BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct, BigDecimal montantMin,
			BigDecimal montantMax, int dureeMinExclue, int dureeMax, BigDecimal seuilEndettementPct, boolean budgetConnu,
			String information) {
	}

	/** Simulation affichée ; tauxEndettementPct vide tant que les revenus et charges ne sont pas connus (CU-363). */
	public record Resultat(long id, BigDecimal montant, int dureeMois, BigDecimal tauxNominalPct,
			BigDecimal tauxAssurancePct, BigDecimal mensualite, BigDecimal mensualiteHorsAssurance,
			BigDecimal assuranceMensuelle, BigDecimal taegPct, BigDecimal coutTotal, BigDecimal montantTotalDu,
			BigDecimal tauxEndettementPct, BigDecimal seuilEndettementPct, OffsetDateTime simuleeLe,
			String information) {
	}

	/** Montant ou durée hors des limites : un message par champ, textes de la story. */
	public static class SimulationRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final Map<String, String> champs;

		SimulationRefusee(String message, Map<String, String> champs) {
			super(message);
			this.champs = champs;
		}

		public Map<String, String> getChamps() {
			return champs;
		}

	}

	@Transactional(readOnly = true)
	public Conditions conditions(String jetonSession) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		TauxCredit.Taux enVigueur = taux.enVigueur();
		return new Conditions(enVigueur.tauxNominalPct(), enVigueur.tauxAssurancePct(), MONTANT_MIN, MONTANT_MAX,
				DUREE_MIN_EXCLUE, DUREE_MAXIMUM, seuilEndettementPct, budgets.budget(cliente).isPresent(), INDICATIF);
	}

	@Transactional
	@LogMetier(message = "simulation de crédit calculée", messageEchec = "simulation de crédit refusée")
	public Resultat simuler(String jetonSession, Demande demande) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		valider(demande);
		TauxCredit.Taux enVigueur = taux.enVigueur();
		var calcul = CalculCredit.calculer(demande.montant(), demande.dureeMois(), enVigueur.tauxNominalPct(),
				enVigueur.tauxAssurancePct());
		BigDecimal tauxUsure = usure.enVigueur();
		if (calcul.taegPct().compareTo(tauxUsure) > 0) {
			throw new SimulationRefusee("Ce crédit ne peut pas être proposé : son TAEG (" + TauxUsure.libelle(calcul.taegPct())
					+ ") dépasse le taux d'usure (" + TauxUsure.libelle(tauxUsure) + ").", Map.of());
		}
		BigDecimal endettement = budgets.budget(cliente)
				.map(b -> CalculCredit.tauxEndettement(b.revenusNets(), b.charges(), calcul.mensualite())).orElse(null);
		SimulationCredit simulation = simulations.save(new SimulationCredit(cliente, demande.montant(),
				demande.dureeMois(), enVigueur, calcul.mensualite(), calcul.taegPct(), calcul.coutTotal(), endettement,
				dateMetier.maintenant().toOffsetDateTime()));
		return new Resultat(simulation.getId(), demande.montant(), demande.dureeMois(), enVigueur.tauxNominalPct(),
				enVigueur.tauxAssurancePct(), calcul.mensualite(), calcul.mensualiteHorsAssurance(),
				calcul.assuranceMensuelle(), calcul.taegPct(), calcul.coutTotal(), calcul.montantTotalDu(), endettement,
				seuilEndettementPct, DateMetier.heureDeParis(simulation.getSimuleeLe()), INDICATIF);
	}

	private static void valider(Demande demande) {
		Map<String, String> champs = new LinkedHashMap<>();
		BigDecimal montant = demande == null ? null : demande.montant();
		if (montant == null || montant.compareTo(MONTANT_MIN) < 0 || montant.compareTo(MONTANT_MAX) > 0
				|| montant.stripTrailingZeros().scale() > 2) {
			champs.put("montant", MONTANT);
		}
		Integer duree = demande == null ? null : demande.dureeMois();
		if (duree == null || duree <= DUREE_MIN_EXCLUE) {
			champs.put("dureeMois", DUREE_MIN);
		} else if (duree > DUREE_MAXIMUM) {
			champs.put("dureeMois", DUREE_MAX);
		}
		if (!champs.isEmpty()) {
			throw new SimulationRefusee("Vérifiez le montant et la durée.", champs);
		}
	}

	private void exigerActive() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

}
