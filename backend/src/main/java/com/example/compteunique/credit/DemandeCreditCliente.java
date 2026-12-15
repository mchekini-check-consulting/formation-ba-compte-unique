package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.FicheInformationCredit.SimulationIntrouvable;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-366 : faire sa demande de crédit depuis une simulation, après avoir lu sa fiche d'information (CU-357). Il faut
 * un compte courant ouvert et une situation financière à jour (CU-363, moins de 12 mois). Montant et durée viennent de
 * la simulation ; une seule demande par simulation (la redemander renvoie la même). Statut « Demandée » ; un montant
 * hors de 200 € à 75 000 € est enregistré « Refusée », motif « Montant hors cadre ». La décision viendra avec CU-367.
 * Choix de la BA du 15/12/2026.
 */
@Service
@Loggable
public class DemandeCreditCliente {

	static final String COMPTE_FERME = "Pour demander un crédit, vous devez d'abord avoir un compte courant ouvert.";
	static final String FICHE_NON_LUE = "Cochez « J'ai lu la fiche d'information » avant de faire votre demande.";
	static final String SITUATION_A_DECLARER = "Déclarez vos revenus et vos charges avant de faire votre demande.";
	static final String HORS_CADRE = "Montant hors cadre";
	static final String LIEN_SITUATION = "situation-financiere";

	private final CompteService comptes;
	private final SimulationCreditRepository simulations;
	private final DemandeCreditRepository demandes;
	private final FicheInformationCredit fiches;
	private final BudgetCliente budgets;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	@SuppressWarnings("java:S107")
	public DemandeCreditCliente(CompteService comptes, SimulationCreditRepository simulations,
			DemandeCreditRepository demandes, FicheInformationCredit fiches, BudgetCliente budgets,
			DateMetier dateMetier, Fonctionnalites fonctionnalites) {
		this.comptes = comptes;
		this.simulations = simulations;
		this.demandes = demandes;
		this.fiches = fiches;
		this.budgets = budgets;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	/** Demande affichée : statut en toutes lettres (« Demandée », « Refusée ») et motif d'un refus. */
	public record Demande(long id, long simulationId, BigDecimal montant, int dureeMois, String statut, String motif,
			OffsetDateTime demandeeLe) {
	}

	/** Demande impossible pour l'instant : message, et page où y remédier (« situation-financiere ») s'il y en a une. */
	public static class DemandeImpossible extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final String lien;

		DemandeImpossible(String message, String lien) {
			super(message);
			this.lien = lien;
		}

		public String getLien() {
			return lien;
		}

	}

	/**
	 * Au clic sur « Faire une demande », avant le récapitulatif : la demande déjà faite depuis cette simulation, ou
	 * rien si elle peut être faite ; sinon le refus (compte clôturé, fiche non lue, situation à déclarer).
	 */
	@Transactional(readOnly = true)
	public Optional<Demande> preparer(String jetonSession, long simulationId) {
		Contexte contexte = contexte(jetonSession, simulationId);
		Optional<DemandeCredit> existante = demandes.findBySimulationIdAndCustomerId(simulationId, contexte.cliente());
		if (existante.isEmpty()) {
			exigerPrete(contexte.cliente(), simulationId);
		}
		return existante.map(DemandeCreditCliente::vue);
	}

	/** Critères 2 et 3 : « Valider ma demande ». */
	@Transactional
	@LogMetier(message = "demande de crédit enregistrée", messageEchec = "demande de crédit refusée")
	public Demande demander(String jetonSession, long simulationId) {
		Contexte contexte = contexte(jetonSession, simulationId);
		Optional<DemandeCredit> existante = demandes.findBySimulationIdAndCustomerId(simulationId, contexte.cliente());
		if (existante.isPresent()) {
			return vue(existante.get());
		}
		exigerPrete(contexte.cliente(), simulationId);
		SimulationCredit s = contexte.simulation();
		boolean horsCadre = s.getMontant().compareTo(SimulateurCredit.MONTANT_MIN) < 0
				|| s.getMontant().compareTo(SimulateurCredit.MONTANT_MAX) > 0;
		return vue(demandes.save(new DemandeCredit(contexte.cliente(), simulationId, s.getMontant(), s.getDureeMois(),
				horsCadre ? DemandeCredit.REFUSEE : DemandeCredit.DEMANDEE, horsCadre ? HORS_CADRE : null,
				dateMetier.maintenant().toOffsetDateTime())));
	}

	private record Contexte(UUID cliente, SimulationCredit simulation) {
	}

	/** Interrupteur, critère 1 (compte courant ouvert) et simulation de la cliente. */
	private Contexte contexte(String jetonSession, long simulationId) {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(SimulateurCredit.INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SimulateurCredit.INDISPONIBLE);
		}
		Compte compte = comptes.compteCourant(jetonSession);
		if (!compte.isActif()) {
			throw new DemandeImpossible(COMPTE_FERME, null);
		}
		UUID cliente = compte.getCustomerId();
		SimulationCredit simulation = simulations.findById(simulationId)
				.filter(s -> s.getCustomerId().equals(cliente)).orElseThrow(SimulationIntrouvable::new);
		return new Contexte(cliente, simulation);
	}

	private void exigerPrete(UUID cliente, long simulationId) {
		if (!fiches.estLue(cliente, simulationId)) {
			throw new DemandeImpossible(FICHE_NON_LUE, null);
		}
		if (budgets.budget(cliente).isEmpty()) {
			throw new DemandeImpossible(SITUATION_A_DECLARER, LIEN_SITUATION);
		}
	}

	private static Demande vue(DemandeCredit d) {
		return new Demande(d.getId(), d.getSimulationId(), d.getMontant(), d.getDureeMois(),
				DemandeCredit.REFUSEE.equals(d.getStatut()) ? "Refusée" : "Demandée", d.getMotif(),
				DateMetier.heureDeParis(d.getDemandeeLe()));
	}

}
