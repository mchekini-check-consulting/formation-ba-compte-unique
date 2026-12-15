package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.Loggable;

/**
 * CU-367 : décision sur une demande de crédit « Demandée » (règle PO du 23/11/2026, choix BA du 15/12/2026).
 * Taux d'endettement = (loyer ou mensualité immobilière + crédits en cours + nouvelle mensualité) / revenus nets,
 * depuis la situation financière (CU-363) et la mensualité de la simulation. Jusqu'au seuil inclus (paramètre
 * app.credit.seuil-endettement, 35 %) : acceptée, sauf incident de paiement à la Banque de France ; au-delà : refusée,
 * « Capacité de remboursement insuffisante ». Banque de France indisponible : rien n'est décidé, la demande reste
 * « Demandée » et la cliente peut relancer.
 */
@Service
@Loggable
public class DecisionCredit {

	static final String CAPACITE_INSUFFISANTE = "Capacité de remboursement insuffisante";
	static final String INCIDENT = "Incident de paiement inscrit au fichier de la Banque de France";

	private final BanqueDeFrance banqueDeFrance;
	private final BudgetCliente budgets;
	private final DossierRepository dossiers;
	private final DateMetier dateMetier;
	private final BigDecimal seuilEndettementPct;

	public DecisionCredit(BanqueDeFrance banqueDeFrance, BudgetCliente budgets, DossierRepository dossiers,
			DateMetier dateMetier, @Value("${app.credit.seuil-endettement}") BigDecimal seuilEndettementPct) {
		this.banqueDeFrance = banqueDeFrance;
		this.budgets = budgets;
		this.dossiers = dossiers;
		this.dateMetier = dateMetier;
		this.seuilEndettementPct = seuilEndettementPct;
	}

	/**
	 * Décide la demande (acceptée ou refusée) et renvoie vrai ; faux si la Banque de France n'a pas répondu. La
	 * situation financière doit être à jour (vérifié avant par DemandeCreditCliente).
	 */
	boolean decider(DemandeCredit demande, SimulationCredit simulation, Compte compte, String casDeTest) {
		Optional<BudgetCliente.Budget> budget = budgets.budget(compte.getCustomerId());
		if (budget.isEmpty()) {
			return false;
		}
		BanqueDeFrance.Personne personne = dossiers.findById(compte.getDossierId())
				.map(d -> new BanqueDeFrance.Personne(d.getNomNaissance(), d.getPrenoms(), d.getDateNaissance()))
				.orElse(null);
		BanqueDeFrance.Resultat consultation = personne == null ? BanqueDeFrance.Resultat.INDISPONIBLE
				: banqueDeFrance.consulter(String.valueOf(demande.getId()), personne, casDeTest);
		if (consultation == BanqueDeFrance.Resultat.INDISPONIBLE) {
			return false;
		}
		BudgetCliente.Budget b = budget.get();
		BigDecimal mensualite = simulation.getMensualite();
		BigDecimal taux = CalculCredit.tauxEndettement(b.revenusNets(), b.charges(), mensualite);
		demande.retenir(b, mensualite, taux, seuilEndettementPct, consultation.name());
		var maintenant = dateMetier.maintenant().toOffsetDateTime();
		if (taux == null || taux.compareTo(seuilEndettementPct) > 0) {
			demande.refuser(CAPACITE_INSUFFISANTE, maintenant);
		} else if (consultation == BanqueDeFrance.Resultat.INCIDENT_DE_PAIEMENT) {
			demande.refuser(INCIDENT, maintenant);
		} else {
			demande.accepter(maintenant);
		}
		return true;
	}

}
