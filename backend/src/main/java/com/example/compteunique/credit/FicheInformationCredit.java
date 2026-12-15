package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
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
 * CU-357 : fiche d'information d'une simulation de crédit, à lire avant de faire une demande. Chaque ouverture est
 * enregistrée (date et heure métier, version de la fiche). La case « J'ai lu la fiche d'information » ne peut être
 * cochée qu'après l'ouverture ; elle vaut pour une simulation : une nouvelle simulation repart d'une case décochée.
 * <p>
 * Fiche simplifiée et provisoire (BA, 15/12/2026), remplie depuis la simulation ; elle sera remplacée par la fiche
 * officielle (FIPEN) quand son texte sera fourni : changer {@link #VERSION} oblige alors à la relire.
 */
@Service
@Loggable
public class FicheInformationCredit {

	static final String VERSION = "2026-12-provisoire";
	static final String PRETEUR = "Banque Compte unique";
	static final String TYPE_CREDIT = "Prêt personnel (crédit à la consommation) à taux fixe";
	static final List<String> MENTIONS = List.of(
			"Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous "
					+ "engager.",
			"La décision dépend de votre capacité de remboursement, vérifiée avant toute offre de prêt.",
			"Droit de rétractation : vous disposez de 14 jours calendaires à compter de l'acceptation de l'offre pour "
					+ "renoncer à votre crédit, sans avoir à vous justifier.",
			"L'assurance emprunteur est incluse dans la mensualité et dans le TAEG.",
			"Document provisoire : il sera remplacé par la fiche d'information officielle.");
	static final String NON_OUVERTE = "Ouvrez la fiche d'information avant de cocher la case.";
	static final String INTROUVABLE = "Simulation introuvable";

	private final CompteService comptes;
	private final SimulationCreditRepository simulations;
	private final ConsultationFicheRepository consultations;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	public FicheInformationCredit(CompteService comptes, SimulationCreditRepository simulations,
			ConsultationFicheRepository consultations, DateMetier dateMetier, Fonctionnalites fonctionnalites) {
		this.comptes = comptes;
		this.simulations = simulations;
		this.consultations = consultations;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	/** La fiche d'une simulation : rubriques chiffrées, mentions, et ce que la cliente en a fait. */
	public record Fiche(long simulationId, String version, String preteur, String typeCredit, BigDecimal montant,
			int dureeMois, BigDecimal tauxNominalPct, BigDecimal taegPct, BigDecimal mensualite,
			BigDecimal assuranceMensuelle, BigDecimal tauxAssurancePct, BigDecimal coutTotal,
			BigDecimal montantTotalDu, List<String> mentions, OffsetDateTime ouverteLe, boolean lue) {
	}

	/** Simulation d'une autre cliente ou inconnue : même réponse, rien n'est révélé. */
	public static class SimulationIntrouvable extends RuntimeException {

		private static final long serialVersionUID = 1L;

		SimulationIntrouvable() {
			super(INTROUVABLE);
		}

	}

	/** Critère 1 : l'ouverture est enregistrée avec sa date, son heure et la version de la fiche. */
	@Transactional
	@LogMetier(message = "fiche d'information du crédit ouverte", messageEchec = "ouverture de la fiche refusée")
	public Fiche ouvrir(String jetonSession, long simulationId) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		SimulationCredit simulation = simulation(cliente, simulationId);
		ConsultationFiche consultation = consultations.save(new ConsultationFiche(cliente, simulationId, VERSION,
				dateMetier.maintenant().toOffsetDateTime()));
		return fiche(simulation, consultation);
	}

	/** Critère 2 : coche « J'ai lu la fiche d'information » ; refusé tant que la fiche n'a pas été ouverte. */
	@Transactional
	@LogMetier(message = "fiche d'information du crédit lue", messageEchec = "lecture de la fiche refusée")
	public Fiche cocher(String jetonSession, long simulationId) {
		exigerActive();
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		SimulationCredit simulation = simulation(cliente, simulationId);
		ConsultationFiche consultation = consultations
				.findFirstByCustomerIdAndSimulationIdAndVersionFicheOrderByIdDesc(cliente, simulationId, VERSION)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, NON_OUVERTE));
		if (consultation.getCocheeLe() == null) {
			consultation.cocher(dateMetier.maintenant().toOffsetDateTime());
		}
		return fiche(simulation, consultation);
	}

	/** Pour CU-366 : « Faire une demande » n'est possible que si la fiche de cette simulation a été lue. */
	@Transactional(readOnly = true)
	public boolean estLue(UUID customerId, long simulationId) {
		return consultations.existsByCustomerIdAndSimulationIdAndVersionFicheAndCocheeLeIsNotNull(customerId,
				simulationId, VERSION);
	}

	private SimulationCredit simulation(UUID cliente, long simulationId) {
		return simulations.findById(simulationId).filter(s -> s.getCustomerId().equals(cliente))
				.orElseThrow(SimulationIntrouvable::new);
	}

	private static Fiche fiche(SimulationCredit s, ConsultationFiche consultation) {
		var calcul = CalculCredit.calculer(s.getMontant(), s.getDureeMois(), s.getTauxNominalPct(),
				s.getTauxAssurancePct());
		return new Fiche(s.getId(), VERSION, PRETEUR, TYPE_CREDIT, s.getMontant(), s.getDureeMois(),
				s.getTauxNominalPct(), s.getTaegPct(), s.getMensualite(), calcul.assuranceMensuelle(),
				s.getTauxAssurancePct(), s.getCoutTotal(), s.getMontant().add(s.getCoutTotal()), MENTIONS,
				DateMetier.heureDeParis(consultation.getOuverteLe()), consultation.getCocheeLe() != null);
	}

	private void exigerActive() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(SimulateurCredit.INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SimulateurCredit.INDISPONIBLE);
		}
	}

}
