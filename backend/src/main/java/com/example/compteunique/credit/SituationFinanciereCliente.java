package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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
 * CU-363 : la cliente déclare ses revenus, ses charges et ses crédits en cours (montants mensuels). Chaque déclaration
 * est enregistrée avec sa date et remplace les précédentes. Formulaire ouvert depuis le simulateur (BA, 15/12/2026),
 * avant CU-357 : il sera inséré dans le parcours de demande avec CU-366.
 * <p>
 * Montants de plus de 12 mois (BA, 15/12/2026) : affichés pré-remplis avec un message, mais le simulateur ne s'en sert
 * pas tant que la cliente ne les a pas revalidés.
 */
@Service
@Loggable
public class SituationFinanciereCliente implements BudgetCliente {

	static final String REVENUS = "Indiquez vos revenus mensuels";
	static final String MONTANT = "Indiquez un montant mensuel en euros, de 0 € à 1 000 000 €";
	static final String A_VERIFIER = "Ces montants datent de plus de 12 mois : vérifiez-les et validez.";
	static final BigDecimal MAXIMUM = new BigDecimal("1000000");
	static final int VALIDITE_MOIS = 12;

	private final CompteService comptes;
	private final SituationFinanciereRepository situations;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	public SituationFinanciereCliente(CompteService comptes, SituationFinanciereRepository situations,
			DateMetier dateMetier, Fonctionnalites fonctionnalites) {
		this.comptes = comptes;
		this.situations = situations;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	public record Saisie(BigDecimal revenusNets, BigDecimal loyerOuCreditImmobilier, BigDecimal creditsEnCours) {
	}

	/**
	 * Formulaire : montants vides et declareeLe vide si rien n'a encore été déclaré ; aJour faux et message affiché si
	 * la dernière déclaration date de plus de 12 mois.
	 */
	public record Etat(BigDecimal revenusNets, BigDecimal loyerOuCreditImmobilier, BigDecimal creditsEnCours,
			OffsetDateTime declareeLe, boolean aJour, String message) {
	}

	/** Montant manquant ou hors limites : un message par champ. */
	public static class SaisieRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final Map<String, String> champs;

		SaisieRefusee(Map<String, String> champs) {
			super("Vérifiez les montants saisis.");
			this.champs = champs;
		}

		public Map<String, String> getChamps() {
			return champs;
		}

	}

	@Transactional(readOnly = true)
	public Etat consulter(String jetonSession) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		return situations.findFirstByCustomerIdOrderByIdDesc(cliente).map(this::etat)
				.orElse(new Etat(null, null, null, null, false, null));
	}

	@Transactional
	@LogMetier(message = "revenus et charges déclarés", messageEchec = "déclaration de revenus et charges refusée")
	public Etat declarer(String jetonSession, Saisie saisie) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		Budget budget = valider(saisie);
		return etat(situations.save(new SituationFinanciere(cliente, budget, dateMetier.maintenant().toOffsetDateTime())));
	}

	/** Le simulateur (CU-355) ne reprend que les montants déclarés il y a moins de 12 mois. */
	@Override
	@Transactional(readOnly = true)
	public Optional<Budget> budget(UUID customerId) {
		return situations.findFirstByCustomerIdOrderByIdDesc(customerId).filter(s -> aJour(s.getDeclareeLe()))
				.map(SituationFinanciere::budget);
	}

	private Etat etat(SituationFinanciere situation) {
		Budget b = situation.budget();
		boolean aJour = aJour(situation.getDeclareeLe());
		return new Etat(b.revenusNets(), b.loyerOuCreditImmobilier(), b.creditsEnCours(),
				DateMetier.heureDeParis(situation.getDeclareeLe()), aJour, aJour ? null : A_VERIFIER);
	}

	private boolean aJour(OffsetDateTime declareeLe) {
		return declareeLe.atZoneSameInstant(DateMetier.PARIS).plusMonths(VALIDITE_MOIS).isAfter(dateMetier.maintenant());
	}

	private static Budget valider(Saisie saisie) {
		Map<String, String> champs = new LinkedHashMap<>();
		BigDecimal revenus = saisie == null ? null : saisie.revenusNets();
		if (revenus == null || revenus.signum() <= 0) {
			champs.put("revenusNets", REVENUS);
		} else if (!valide(revenus)) {
			champs.put("revenusNets", MONTANT);
		}
		BigDecimal loyer = saisie == null ? null : saisie.loyerOuCreditImmobilier();
		if (!valide(loyer)) {
			champs.put("loyerOuCreditImmobilier", MONTANT);
		}
		BigDecimal credits = saisie == null ? null : saisie.creditsEnCours();
		if (!valide(credits)) {
			champs.put("creditsEnCours", MONTANT);
		}
		if (!champs.isEmpty()) {
			throw new SaisieRefusee(champs);
		}
		return new Budget(revenus, loyer, credits);
	}

	private static boolean valide(BigDecimal montant) {
		return montant != null && montant.signum() >= 0 && montant.compareTo(MAXIMUM) <= 0
				&& montant.stripTrailingZeros().scale() <= 2;
	}

	private void exigerActive() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(SimulateurCredit.INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SimulateurCredit.INDISPONIBLE);
		}
	}

}
