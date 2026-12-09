package com.example.compteunique.execution;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.arrondi.DecimalesParts;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.CatalogueService.ValeurLiquidative;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.execution.OrdreNet.ReponseNet;
import com.example.compteunique.execution.OrdreNonExecute.Resultat;
import com.example.compteunique.execution.SocieteDeGestion.Reponse;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.ordres.SuiviOrdres;
import com.example.compteunique.ordres.SuiviOrdres.OrdreAExecuter;
import com.example.compteunique.ordres.TypeOrdre;

/**
 * CU-377 (TECH-09) : exécution quotidienne des ordres à la valeur liquidative (ADR-001, sections 3 bis et 4), dans une
 * seule transaction avec ses événements (outbox).
 * <ul>
 * <li>Un ordre est exécuté à la première VL datée du jour prévu ou d'un jour suivant (décision PO D1) ; sans VL, il
 * reste « en cours ».</li>
 * <li>Par support et par jour, achats et ventes se compensent : un seul ordre net est transmis à la société de
 * gestion. Rejeté : tous les ordres du support le sont, leur montant redevient disponible.</li>
 * <li>Vente : parts = montant ÷ VL, plafonnées aux parts détenues (D4) ; le montant réel remplace l'estimation.</li>
 * <li>Arbitrage entre deux UC : la vente, puis l'achat à la VL suivante avec le montant obtenu. Support d'arrivée
 * suspendu ou retiré : tout est rejeté avant la vente ; suspendu après la vente : montant en attente de décision et
 * alerte à l'équipe (D7).</li>
 * <li>Fonds en euros : pas de VL ; en euros, à sa date de valeur = date d'exécution prévue (D2).</li>
 * <li>Support d'arrivée retiré après la demande (versement ou arbitrage) : seul l'ordre de ce support est rejeté.</li>
 * <li>Versement rejeté : alerte à l'équipe, pour un remboursement à la main avant PER-05 et AV-03 (D6).</li>
 * </ul>
 */
@Service
@Loggable
public class ExecutionDesOrdres {

	static final String ORIGINE_ALERTE = "Exécution des ordres";
	static final String VL_ABSENTE = "Valeur liquidative pas encore publiée";
	static final String ACHAT_A_SUIVRE = "Vente exécutée, achat à la valeur liquidative suivante";
	static final String SUPPORT_RETIRE = "Support retiré du catalogue";
	static final String ARRIVEE_SUSPENDUE = "Support d'arrivée suspendu par la société de gestion";
	static final String RIEN_A_VENDRE = "Aucune part détenue sur le support à vendre";

	/** Une exécution prête : un ordre, un sens, un support. VL et parts vides pour le fonds en euros. */
	record Jambe(OrdreAExecuter ordre, Sens sens, String support, BigDecimal montant, BigDecimal parts,
			BigDecimal valeurLiquidative, LocalDate dateVl, LocalDate dateValeur) {
	}

	private final SuiviOrdres ordres;
	private final CatalogueService catalogue;
	private final PositionsContrat positions;
	private final SocieteDeGestion societe;
	private final ModeDeGestion gestion;
	private final DecimalesParts decimales;
	private final DateMetier dateMetier;
	private final Evenements evenements;
	private final AlertesEquipe alertes;
	private final ExecutionDuJourRepository jours;
	private final OrdreNetRepository nets;
	private final ExecutionOrdreRepository executions;
	private final OrdreNonExecuteRepository nonExecutes;
	private final ArbitrageEnAttenteRepository enAttente;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	ExecutionDesOrdres(SuiviOrdres ordres, CatalogueService catalogue, PositionsContrat positions,
			SocieteDeGestion societe, ModeDeGestion gestion, DecimalesParts decimales, DateMetier dateMetier,
			Evenements evenements, AlertesEquipe alertes, ExecutionDuJourRepository jours, OrdreNetRepository nets,
			ExecutionOrdreRepository executions, OrdreNonExecuteRepository nonExecutes,
			ArbitrageEnAttenteRepository enAttente) {
		this.ordres = ordres;
		this.catalogue = catalogue;
		this.positions = positions;
		this.societe = societe;
		this.gestion = gestion;
		this.decimales = decimales;
		this.dateMetier = dateMetier;
		this.evenements = evenements;
		this.alertes = alertes;
		this.jours = jours;
		this.nets = nets;
		this.executions = executions;
		this.nonExecutes = nonExecutes;
		this.enAttente = enAttente;
	}

	/** Exécute les ordres du jour ; rien si ce jour l'a déjà été (faux). */
	@Transactional
	@LogMetier(message = "ordres exécutés", messageEchec = "exécution des ordres en échec")
	public boolean executer(LocalDate jour, UUID evenementId) {
		Activite.date(jour);
		if (jours.ouvrir(jour, evenementId, maintenant()) == 0) {
			Activite.sansLigne(); // jour déjà exécuté
			return false;
		}
		ExecutionDuJour execution = jours.findByDateMetier(jour).orElseThrow();
		new Passage(execution, jour).derouler();
		return true;
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	/** Produit du contrat : celui du module Gestion, ou le préfixe du numéro pour un contrat de test ; vide sinon. */
	private Produit produit(String numeroContrat) {
		return gestion.produit(numeroContrat).or(() -> {
			for (Produit produit : Produit.values()) {
				if (numeroContrat.startsWith(produit.name() + "-")) {
					return Optional.of(produit);
				}
			}
			return Optional.empty();
		}).orElse(null);
	}

	/** Une exécution du jour : l'état de ce passage seulement (positions restantes, compteurs, alertes). */
	private final class Passage {

		private final ExecutionDuJour execution;
		private final LocalDate jour;
		/** Parts (ou euros du fonds en euros) encore vendables, par contrat et support. */
		private final Map<String, BigDecimal> restant = new HashMap<>();
		private final Map<String, List<Jambe>> parSupport = new TreeMap<>();
		private final List<String> messages = new ArrayList<>();
		private int executes;
		private int rejetes;
		private int enCours;
		/** CU-543 : montant total des exécutions du passage (ligne « ordres exécutés »). */
		private BigDecimal montantTotal = BigDecimal.ZERO;

		private Passage(ExecutionDuJour execution, LocalDate jour) {
			this.execution = execution;
			this.jour = jour;
		}

		private void derouler() {
			Set<UUID> suspendus = enAttente.findAllByOrderByDepuisDesc().stream().map(ArbitrageEnAttente::getOrdreId)
					.collect(Collectors.toSet());
			for (OrdreAExecuter ordre : ordres.aExecuter()) {
				if (!suspendus.contains(ordre.id())) {
					preparer(ordre);
				}
			}
			parSupport.forEach(this::compenser);
			execution.terminer(executes, rejetes, enCours, maintenant());
			Activite.nombre(executes);
			Activite.rejetes(rejetes);
			Activite.montantTotal(montantTotal);
			Map<String, Object> contenu = new LinkedHashMap<>();
			contenu.put("ordresExecutes", executes);
			contenu.put("ordresRejetes", rejetes);
			contenu.put("ordresEnCours", enCours);
			evenements.enregistrer(Topic.ORDRES_EXECUTES, "ExecutionDuJourTerminee", jour.toString(), contenu);
			messages.forEach(message -> alertes.signaler(ORIGINE_ALERTE, message));
		}

		private void preparer(OrdreAExecuter ordre) {
			switch (ordre.type()) {
				case VERSEMENT -> {
					if (FondsEuros.est(ordre.supportArrivee())) {
						executerFonds(ordre, Sens.ACHAT, ordre.montant(), ordre.dateExecutionPrevue());
						ordres.executer(ordre.id(), ordre.montant(), null);
					} else {
						acheter(ordre, ordre.montant(), ordre.dateExecutionPrevue());
					}
				}
				case RACHAT -> {
					if (FondsEuros.est(ordre.supportDepart())) {
						debiterFonds(ordre);
					} else {
						vendre(ordre);
					}
				}
				case ARBITRAGE -> preparerArbitrage(ordre);
			}
		}

		private void debiterFonds(OrdreAExecuter ordre) {
			BigDecimal montant = reserverFonds(ordre);
			if (montant.signum() == 0) {
				rejeter(ordre, RIEN_A_VENDRE);
				return;
			}
			executerFonds(ordre, Sens.VENTE, montant, ordre.dateExecutionPrevue());
			ordres.executer(ordre.id(), montant, null);
		}

		private void preparerArbitrage(OrdreAExecuter ordre) {
			if (ordre.vendu()) {
				// Deux UC : l'achat à la VL suivante, avec le montant réellement obtenu.
				acheter(ordre, ordre.montantVente(), ordre.dateVlVente().plusDays(1));
				return;
			}
			Optional<String> refus = refusArrivee(ordre.supportArrivee());
			if (refus.isPresent()) {
				rejeter(ordre, refus.get());
			} else if (FondsEuros.est(ordre.supportDepart())) {
				// Fonds en euros vers UC : débit et achat ensemble, quand la VL de l'UC est publiée.
				if (vl(ordre.supportArrivee(), ordre.dateExecutionPrevue()).isEmpty()) {
					attendre(ordre, VL_ABSENTE);
					return;
				}
				BigDecimal montant = reserverFonds(ordre);
				if (montant.signum() == 0) {
					rejeter(ordre, RIEN_A_VENDRE);
				} else {
					acheter(ordre, montant, ordre.dateExecutionPrevue());
				}
			} else {
				vendre(ordre);
			}
		}

		/** D7 : support d'arrivée contrôlé avant la vente. */
		private Optional<String> refusArrivee(String support) {
			if (FondsEuros.est(support)) {
				return Optional.empty();
			}
			if (retire(support)) {
				return Optional.of(SUPPORT_RETIRE);
			}
			return societe.estSuspendu(support) ? Optional.of(ARRIVEE_SUSPENDUE) : Optional.empty();
		}

		private boolean retire(String support) {
			return catalogue.support(support).map(SupportUc::retire).orElse(false);
		}

		private void acheter(OrdreAExecuter ordre, BigDecimal montant, LocalDate aPartirDe) {
			// Décision PO du 30/11/2026 : un support retiré n'accepte plus aucun investissement entrant.
			if (retire(ordre.supportArrivee())) {
				refuser(ordre, SUPPORT_RETIRE);
				return;
			}
			Optional<ValeurLiquidative> vl = vl(ordre.supportArrivee(), aPartirDe);
			if (vl.isEmpty()) {
				attendre(ordre, ordre.vendu() ? ACHAT_A_SUIVRE : VL_ABSENTE);
				return;
			}
			ajouter(new Jambe(ordre, Sens.ACHAT, ordre.supportArrivee(), montant,
					decimales.parts(montant, vl.get().valeur()), vl.get().valeur(), vl.get().dateVl(),
					vl.get().dateVl()));
		}

		private void vendre(OrdreAExecuter ordre) {
			Optional<ValeurLiquidative> vl = vl(ordre.supportDepart(), ordre.dateExecutionPrevue());
			if (vl.isEmpty()) {
				attendre(ordre, VL_ABSENTE);
				return;
			}
			BigDecimal valeur = vl.get().valeur();
			BigDecimal detenues = restant(ordre);
			BigDecimal parts = (ordre.nombreParts() != null ? ordre.nombreParts()
					: decimales.parts(ordre.montant(), valeur)).min(detenues);
			if (parts.signum() <= 0) {
				rejeter(ordre, RIEN_A_VENDRE);
				return;
			}
			restant.put(cle(ordre), detenues.subtract(parts));
			ajouter(new Jambe(ordre, Sens.VENTE, ordre.supportDepart(), Arrondi.euros(parts.multiply(valeur)), parts,
					valeur, vl.get().dateVl(), vl.get().dateVl()));
		}

		private void ajouter(Jambe jambe) {
			parSupport.computeIfAbsent(jambe.support(), support -> new ArrayList<>()).add(jambe);
		}

		private Optional<ValeurLiquidative> vl(String support, LocalDate aPartirDe) {
			return catalogue.premiereValeurLiquidative(support, aPartirDe, jour);
		}

		private static String cle(OrdreAExecuter ordre) {
			return ordre.numeroContrat() + "|" + ordre.supportDepart();
		}

		private BigDecimal restant(OrdreAExecuter ordre) {
			return restant.computeIfAbsent(cle(ordre), cle -> FondsEuros.est(ordre.supportDepart())
					? positions.encours(ordre.numeroContrat(), FondsEuros.CODE)
					: positions.parts(ordre.numeroContrat(), ordre.supportDepart()));
		}

		private BigDecimal reserverFonds(OrdreAExecuter ordre) {
			BigDecimal detenu = restant(ordre);
			BigDecimal montant = ordre.montant().min(detenu).max(BigDecimal.ZERO);
			restant.put(cle(ordre), detenu.subtract(montant));
			return montant;
		}

		/** Un seul ordre net par support : achats moins ventes, transmis à la société de gestion s'il n'est pas nul. */
		private void compenser(String support, List<Jambe> jambes) {
			BigDecimal net = jambes.stream().map(j -> j.sens() == Sens.ACHAT ? j.montant() : j.montant().negate())
					.reduce(BigDecimal.ZERO, BigDecimal::add);
			Sens sens = net.signum() == 0 ? Sens.NUL : net.signum() > 0 ? Sens.ACHAT : Sens.VENTE;
			Reponse reponse = sens == Sens.NUL ? Reponse.accepter() : societe.transmettre(support, sens, net.abs());
			ReponseNet reponseNet = sens == Sens.NUL ? ReponseNet.NON_TRANSMIS
					: reponse.acceptee() ? ReponseNet.ACCEPTE : ReponseNet.REJETE;
			OrdreNet ordreNet = nets.save(new OrdreNet(execution.getId(), support, sens, net.abs(), maintenant(),
					reponseNet, reponse.motif()));
			for (Jambe jambe : jambes) {
				if (!reponse.acceptee()) {
					refuser(jambe.ordre(), reponse.motif());
				} else if (jambe.ordre().type() == TypeOrdre.ARBITRAGE) {
					executerArbitrage(jambe, ordreNet.getId());
				} else {
					enregistrer(jambe, ordreNet.getId());
					ordres.executer(jambe.ordre().id(), jambe.montant(), jambe.parts());
				}
			}
		}

		private void executerArbitrage(Jambe jambe, Long netId) {
			OrdreAExecuter ordre = jambe.ordre();
			if (jambe.sens() == Sens.ACHAT) {
				if (!ordre.vendu()) {
					executerFonds(ordre, Sens.VENTE, jambe.montant(), ordre.dateExecutionPrevue());
				}
				enregistrer(jambe, netId);
				ordres.executer(ordre.id(), jambe.montant(), jambe.parts());
				return;
			}
			enregistrer(jambe, netId);
			if (FondsEuros.est(ordre.supportArrivee())) {
				executerFonds(ordre, Sens.ACHAT, jambe.montant(), jambe.dateVl());
				ordres.executer(ordre.id(), jambe.montant(), null);
			} else {
				ordres.vendu(ordre.id(), jambe.montant(), jambe.dateVl());
				noterEnCours(ordre, ACHAT_A_SUIVRE);
			}
		}

		/** Rejet, ou montant en attente de décision si la vente de l'arbitrage est déjà faite (D7). */
		private void refuser(OrdreAExecuter ordre, String motif) {
			if (!ordre.vendu()) {
				rejeter(ordre, motif);
				return;
			}
			enAttente.save(new ArbitrageEnAttente(ordre, motif, maintenant()));
			ordres.mettreEnCours(ordre.id());
			noterEnCours(ordre, "En attente de décision : " + motif);
			messages.add("Arbitrage en attente de décision : contrat " + ordre.numeroContrat() + ", "
					+ ordre.montantVente().toPlainString() + " € obtenus de la vente de " + ordre.supportDepart()
					+ ", achat de " + ordre.supportArrivee() + " rejeté (" + motif + ")");
		}

		private void executerFonds(OrdreAExecuter ordre, Sens sens, BigDecimal montant, LocalDate dateValeur) {
			enregistrer(new Jambe(ordre, sens, FondsEuros.CODE, montant, null, null, null, dateValeur), null);
		}

		private void enregistrer(Jambe jambe, Long netId) {
			OrdreAExecuter ordre = jambe.ordre();
			UUID id = UUID.randomUUID();
			Map<String, Object> contenu = new LinkedHashMap<>();
			contenu.put("executionId", id.toString());
			contenu.put("ordreId", ordre.id().toString());
			contenu.put("type", ordre.type().name());
			contenu.put("numeroContrat", ordre.numeroContrat());
			contenu.put("sens", jambe.sens().name());
			contenu.put("support", jambe.support());
			contenu.put("montant", jambe.montant().toPlainString());
			contenu.put("dateValeur", jambe.dateValeur().toString());
			if (jambe.parts() != null) {
				contenu.put("nombreParts", jambe.parts().toPlainString());
				contenu.put("valeurLiquidative", jambe.valeurLiquidative().toPlainString());
				contenu.put("dateVl", jambe.dateVl().toString());
			}
			UUID evenementId = evenements.enregistrer(Topic.ORDRES_EXECUTES, "OrdreExecute", ordre.numeroContrat(),
					contenu);
			executions.save(new ExecutionOrdre(id, execution.getId(), jambe, produit(ordre.numeroContrat()), netId,
					evenementId, maintenant()));
			executes++;
			montantTotal = montantTotal.add(jambe.montant());
		}

		private void rejeter(OrdreAExecuter ordre, String motif) {
			ordres.rejeter(ordre.id(), motif);
			nonExecutes.save(new OrdreNonExecute(execution.getId(), ordre, Resultat.REJETE, motif));
			rejetes++;
			Map<String, Object> contenu = new LinkedHashMap<>();
			contenu.put("ordreId", ordre.id().toString());
			contenu.put("type", ordre.type().name());
			contenu.put("numeroContrat", ordre.numeroContrat());
			if (ordre.montant() != null) {
				contenu.put("montant", ordre.montant().toPlainString());
			} else {
				contenu.put("nombreParts", ordre.nombreParts().toPlainString());
			}
			contenu.put("motif", motif);
			// Décision PO V9 du 02/12/2026 : un versement rejeté est remboursé automatiquement par le module Versement, qui
			// lit cet événement (fin de l'alerte D6 « à rembourser à la main »).
			evenements.enregistrer(Topic.ORDRES_EXECUTES, "OrdreRejete", ordre.numeroContrat(), contenu);
		}

		private void attendre(OrdreAExecuter ordre, String motif) {
			ordres.mettreEnCours(ordre.id());
			noterEnCours(ordre, motif);
		}

		private void noterEnCours(OrdreAExecuter ordre, String motif) {
			nonExecutes.save(new OrdreNonExecute(execution.getId(), ordre, Resultat.EN_COURS, motif));
			enCours++;
		}

	}

}
