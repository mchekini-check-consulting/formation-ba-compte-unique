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
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-366 : faire sa demande de crédit depuis une simulation, après avoir lu sa fiche d'information (CU-357). Il faut
 * un compte courant ouvert et une situation financière à jour (CU-363, moins de 12 mois). Montant et durée viennent de
 * la simulation ; une seule demande par simulation (la redemander renvoie la même). Un montant hors de 200 € à
 * 75 000 € est enregistré « Refusée », motif « Montant hors cadre ». Choix de la BA du 15/12/2026.
 * CU-367 : la décision est prise à la validation (DecisionCredit) ; si la Banque de France ne répond pas, la demande
 * reste « Demandée » et « Obtenir la décision » (même appel) relance la vérification. Un refus peut faire l'objet
 * d'une explication écrite, déposée dans « Mes documents ».
 */
@Service
@Loggable
public class DemandeCreditCliente {

	static final String COMPTE_FERME = "Pour demander un crédit, vous devez d'abord avoir un compte courant ouvert.";
	static final String FICHE_NON_LUE = "Cochez « J'ai lu la fiche d'information » avant de faire votre demande.";
	static final String SITUATION_A_DECLARER = "Déclarez vos revenus et vos charges avant de faire votre demande.";
	static final String HORS_CADRE = "Montant hors cadre";
	static final String LIEN_SITUATION = "situation-financiere";
	static final String VERIFICATION_IMPOSSIBLE = "La vérification n'a pas pu être faite. Réessayez dans quelques minutes.";
	static final String EXPLICATION_IMPOSSIBLE = "Une explication écrite ne peut être demandée que pour une demande refusée.";

	private final CompteService comptes;
	private final SimulationCreditRepository simulations;
	private final DemandeCreditRepository demandes;
	private final FicheInformationCredit fiches;
	private final BudgetCliente budgets;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;
	private final DecisionCredit decisions;
	private final MesDocuments documents;
	private final OffresPret offres;

	@SuppressWarnings({ "java:S107", "PMD.ExcessiveParameterList" })
	public DemandeCreditCliente(CompteService comptes, SimulationCreditRepository simulations,
			DemandeCreditRepository demandes, FicheInformationCredit fiches, BudgetCliente budgets,
			DateMetier dateMetier, Fonctionnalites fonctionnalites, DecisionCredit decisions, MesDocuments documents,
			OffresPret offres) {
		this.comptes = comptes;
		this.simulations = simulations;
		this.demandes = demandes;
		this.fiches = fiches;
		this.budgets = budgets;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
		this.decisions = decisions;
		this.documents = documents;
		this.offres = offres;
	}

	/**
	 * Demande affichée : statut en toutes lettres (« Demandée », « Acceptée », « Refusée »), motif d'un refus, taux
	 * d'endettement calculé et seuil appliqué (CU-367), message (Banque de France indisponible) et explication écrite
	 * déjà demandée ; offre de prêt d'une demande acceptée (CU-368).
	 */
	public record Demande(long id, long simulationId, BigDecimal montant, int dureeMois, String statut, String motif,
			OffsetDateTime demandeeLe, BigDecimal tauxEndettementPct, BigDecimal seuilEndettementPct,
			OffsetDateTime decideeLe, boolean explicationDemandee, String message, OffresPret.Offre offre) {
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
		return existante.map(d -> vue(d, null));
	}

	/**
	 * « Valider ma demande » (CU-366) puis décision (CU-367) ; sur une demande restée « Demandée », relance la
	 * décision (« Obtenir la décision »). casDeTest : résultat simulé de la Banque de France (bouchon seulement).
	 */
	@Transactional
	@LogMetier(message = "demande de crédit traitée", messageEchec = "demande de crédit refusée")
	public Demande demander(String jetonSession, long simulationId, String casDeTest) {
		Contexte contexte = contexte(jetonSession, simulationId);
		Optional<DemandeCredit> existante = demandes.findBySimulationIdAndCustomerId(simulationId, contexte.cliente());
		SimulationCredit s = contexte.simulation();
		if (existante.isPresent() && !DemandeCredit.DEMANDEE.equals(existante.get().getStatut())) {
			// CU-368 : une demande acceptée avant cette version reçoit ici son offre.
			return vue(avecOffre(existante.get(), s), null);
		}
		exigerPrete(contexte.cliente(), simulationId);
		DemandeCredit demande = existante.orElseGet(() -> nouvelle(contexte.cliente(), simulationId, s));
		if (!DemandeCredit.DEMANDEE.equals(demande.getStatut())) {
			return vue(demande, null);
		}
		boolean decidee = decisions.decider(demande, s, contexte.compte(), casDeTest);
		return vue(avecOffre(demande, s), decidee ? null : VERIFICATION_IMPOSSIBLE);
	}

	/** CU-368 : offre préparée dès que la demande est acceptée. */
	private DemandeCredit avecOffre(DemandeCredit demande, SimulationCredit simulation) {
		if (DemandeCredit.ACCEPTEE.equals(demande.getStatut())) {
			offres.preparer(demande, simulation);
		}
		return demande;
	}

	/** CU-367 critère 5 : explication écrite d'un refus, déposée une fois dans « Mes documents ». */
	@Transactional
	@LogMetier(message = "explication de refus de crédit déposée", messageEchec = "explication de refus impossible")
	public Demande expliquer(String jetonSession, long simulationId) {
		Contexte contexte = contexte(jetonSession, simulationId);
		DemandeCredit demande = demandes.findBySimulationIdAndCustomerId(simulationId, contexte.cliente())
				.filter(d -> DemandeCredit.REFUSEE.equals(d.getStatut()))
				.orElseThrow(() -> new DemandeImpossible(EXPLICATION_IMPOSSIBLE, null));
		if (demande.getExplicationDemandeeLe() == null) {
			OffsetDateTime maintenant = dateMetier.maintenant().toOffsetDateTime();
			documents.conserver(contexte.cliente(), new NouveauDocument(TypeDocument.EXPLICATION_REFUS_CREDIT,
					ExplicationRefusCredit.TITRE, ExplicationRefusCredit.VERSION, ExplicationRefusCredit.texte(demande),
					maintenant, null));
			demande.explicationDemandee(maintenant);
		}
		return vue(demande, null);
	}

	private DemandeCredit nouvelle(UUID cliente, long simulationId, SimulationCredit s) {
		boolean horsCadre = s.getMontant().compareTo(SimulateurCredit.MONTANT_MIN) < 0
				|| s.getMontant().compareTo(SimulateurCredit.MONTANT_MAX) > 0;
		return demandes.save(new DemandeCredit(cliente, simulationId, s.getMontant(), s.getDureeMois(),
				horsCadre ? DemandeCredit.REFUSEE : DemandeCredit.DEMANDEE, horsCadre ? HORS_CADRE : null,
				dateMetier.maintenant().toOffsetDateTime()));
	}

	private record Contexte(Compte compte, SimulationCredit simulation) {

		UUID cliente() {
			return compte.getCustomerId();
		}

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
		return new Contexte(compte, simulation);
	}

	private void exigerPrete(UUID cliente, long simulationId) {
		if (!fiches.estLue(cliente, simulationId)) {
			throw new DemandeImpossible(FICHE_NON_LUE, null);
		}
		if (budgets.budget(cliente).isEmpty()) {
			throw new DemandeImpossible(SITUATION_A_DECLARER, LIEN_SITUATION);
		}
	}

	private Demande vue(DemandeCredit d, String message) {
		String statut = switch (d.getStatut()) {
			case DemandeCredit.REFUSEE -> "Refusée";
			case DemandeCredit.ACCEPTEE -> "Acceptée";
			default -> "Demandée";
		};
		return new Demande(d.getId(), d.getSimulationId(), d.getMontant(), d.getDureeMois(), statut, d.getMotif(),
				DateMetier.heureDeParis(d.getDemandeeLe()), d.getTauxEndettement(), d.getSeuilEndettement(),
				d.getDecideeLe() == null ? null : DateMetier.heureDeParis(d.getDecideeLe()),
				d.getExplicationDemandeeLe() != null, message, offres.vue(d).orElse(null));
	}

}
