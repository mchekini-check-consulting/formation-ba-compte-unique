package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.DemandeCreditCliente.DemandeImpossible;
import com.example.compteunique.credit.FicheInformationCredit.SimulationIntrouvable;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-366 : critères d'acceptation de la demande de crédit.
class DemandeCreditClienteTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final long SIMULATION = 41L;
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 15, 10, 30, 0, 0, DateMetier.PARIS);

	private final CompteService comptes = mock(CompteService.class);
	private final SimulationCreditRepository simulations = mock(SimulationCreditRepository.class);
	private final DemandeCreditRepository demandes = mock(DemandeCreditRepository.class);
	private final FicheInformationCredit fiches = mock(FicheInformationCredit.class);
	private final BudgetCliente budgets = mock(BudgetCliente.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final Compte compte = mock(Compte.class);
	private final DecisionCredit decisions = mock(DecisionCredit.class);
	private final MesDocuments documents = mock(MesDocuments.class);
	private final OffresPret offres = mock(OffresPret.class);
	private final DemandeCreditCliente service = new DemandeCreditCliente(comptes, simulations, demandes, fiches,
			budgets, dateMetier, fonctionnalites, decisions, documents, offres);

	private static SimulationCredit simulation(UUID cliente, String montant) {
		SimulationCredit s = new SimulationCredit(cliente, new BigDecimal(montant), 60,
				new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30")), new BigDecimal("193.51"),
				new BigDecimal("6.21"), new BigDecimal("1610.60"), null, MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(s, "id", SIMULATION);
		return s;
	}

	@BeforeEach
	void contexte() {
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.isActif()).thenReturn(true);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, true));
		when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(CLIENTE, "10000.00")));
		when(demandes.findBySimulationIdAndCustomerId(SIMULATION, CLIENTE)).thenReturn(Optional.empty());
		when(demandes.save(any())).thenAnswer(DemandeCreditClienteTest::avecId);
		when(fiches.estLue(CLIENTE, SIMULATION)).thenReturn(true);
		when(budgets.budget(CLIENTE)).thenReturn(Optional.of(new BudgetCliente.Budget(new BigDecimal("3200"),
				new BigDecimal("700"), BigDecimal.ZERO)));
	}

	private static DemandeCredit avecId(org.mockito.invocation.InvocationOnMock appel) {
		DemandeCredit d = appel.getArgument(0);
		ReflectionTestUtils.setField(d, "id", 7L);
		return d;
	}

	private DemandeCredit enregistree() {
		ArgumentCaptor<DemandeCredit> capture = ArgumentCaptor.forClass(DemandeCredit.class);
		verify(demandes).save(capture.capture());
		return capture.getValue();
	}

	@Test
	@DisplayName("Critère 1 : compte courant clôturé, invitée à avoir un compte courant ouvert ; rien n'est enregistré")
	void critere1() {
		when(compte.isActif()).thenReturn(false);

		assertThatThrownBy(() -> service.demander(JETON, SIMULATION, null)).isInstanceOf(DemandeImpossible.class)
				.hasMessage("Pour demander un crédit, vous devez d'abord avoir un compte courant ouvert.");
		assertThatThrownBy(() -> service.preparer(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class);
		verify(demandes, never()).save(any());
	}

	@Test
	@DisplayName("Critère 2 : montant et durée de la simulation enregistrés au statut « Demandée », date et heure de Paris")
	void critere2() {
		assertThat(service.preparer(JETON, SIMULATION)).isEmpty();

		var demande = service.demander(JETON, SIMULATION, null);

		DemandeCredit d = enregistree();
		assertThat(d.getStatut()).isEqualTo("DEMANDEE");
		assertThat(d.getMotif()).isNull();
		assertThat(d.getMontant()).isEqualByComparingTo("10000");
		assertThat(d.getDureeMois()).isEqualTo(60);
		assertThat(d.getDemandeeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(demande.statut()).isEqualTo("Demandée");
		assertThat(demande.simulationId()).isEqualTo(SIMULATION);
		assertThat(demande.demandeeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
	}

	@Test
	@DisplayName("Critère 3 : plus de 75 000 € ou moins de 200 €, enregistrée « Refusée », motif « Montant hors cadre »")
	void critere3() {
		for (String montant : new String[] { "75000.01", "199.99" }) {
			DemandeCreditRepository depot = mock(DemandeCreditRepository.class);
			when(depot.findBySimulationIdAndCustomerId(SIMULATION, CLIENTE)).thenReturn(Optional.empty());
			when(depot.save(any())).thenAnswer(DemandeCreditClienteTest::avecId);
			when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(CLIENTE, montant)));

			var demande = new DemandeCreditCliente(comptes, simulations, depot, fiches, budgets, dateMetier,
					fonctionnalites, decisions, documents, offres).demander(JETON, SIMULATION, null);

			assertThat(demande.statut()).isEqualTo("Refusée");
			assertThat(demande.motif()).isEqualTo("Montant hors cadre");
		}
	}

	@Test
	@DisplayName("Les bornes 200 € et 75 000 € sont dans le cadre")
	void bornes() {
		when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(CLIENTE, "75000.00")));
		assertThat(service.demander(JETON, SIMULATION, null).statut()).isEqualTo("Demandée");
	}

	@Test
	@DisplayName("Une seule demande par simulation : la redemander renvoie celle déjà faite")
	void uneSeuleDemande() {
		DemandeCredit existante = existante("DEMANDEE");
		existante.accepter(MAINTENANT.toOffsetDateTime());
		when(fiches.estLue(CLIENTE, SIMULATION)).thenReturn(false);

		assertThat(service.preparer(JETON, SIMULATION)).map(DemandeCreditCliente.Demande::statut).contains("Acceptée");
		assertThat(service.demander(JETON, SIMULATION, null).montant()).isEqualByComparingTo("10000");
		verify(demandes, never()).save(any());
		verify(decisions, never()).decider(any(), any(), any(), any());
	}

	private DemandeCredit existante(String statut) {
		DemandeCredit existante = new DemandeCredit(CLIENTE, SIMULATION, new BigDecimal("10000.00"), 60, statut,
				null, MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(existante, "id", 7L);
		when(demandes.findBySimulationIdAndCustomerId(SIMULATION, CLIENTE)).thenReturn(Optional.of(existante));
		return existante;
	}

	@Test
	@DisplayName("CU-367 : décision prise à la validation, avec le résultat simulé choisi pour la Banque de France")
	void decisionALaValidation() {
		when(decisions.decider(any(), any(), any(), any())).thenAnswer(appel -> {
			DemandeCredit d = appel.getArgument(0);
			d.retenir(new BudgetCliente.Budget(new BigDecimal("3200"), new BigDecimal("700"), BigDecimal.ZERO),
					new BigDecimal("192.85"), new BigDecimal("27.90"), new BigDecimal("35"), "AUCUN_INCIDENT");
			d.accepter(MAINTENANT.toOffsetDateTime());
			return true;
		});

		var demande = service.demander(JETON, SIMULATION, "SANS_INCIDENT");

		DemandeCredit d = enregistree();
		SimulationCredit s = simulations.findById(SIMULATION).orElseThrow();
		verify(decisions).decider(d, s, compte, "SANS_INCIDENT");
		assertThat(demande.statut()).isEqualTo("Acceptée");
		assertThat(demande.tauxEndettementPct()).isEqualByComparingTo("27.9");
		assertThat(demande.seuilEndettementPct()).isEqualByComparingTo("35");
		assertThat(demande.decideeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(demande.message()).isNull();
	}

	@Test
	@DisplayName("CU-367 : Banque de France indisponible, la demande reste « Demandée » ; « Obtenir la décision » relance")
	void banqueDeFranceIndisponible() {
		var demande = service.demander(JETON, SIMULATION, "INDISPONIBLE");
		assertThat(demande.statut()).isEqualTo("Demandée");
		assertThat(demande.message()).isEqualTo(DemandeCreditCliente.VERIFICATION_IMPOSSIBLE);

		DemandeCredit enAttente = existante("DEMANDEE");
		when(decisions.decider(enAttente, simulations.findById(SIMULATION).orElseThrow(), compte, null))
				.thenAnswer(appel -> {
					enAttente.refuser(DecisionCredit.CAPACITE_INSUFFISANTE, MAINTENANT.toOffsetDateTime());
					return true;
				});
		var relance = service.demander(JETON, SIMULATION, null);
		assertThat(relance.statut()).isEqualTo("Refusée");
		assertThat(relance.motif()).isEqualTo("Capacité de remboursement insuffisante");
		verify(demandes).save(any());
	}

	@Test
	@DisplayName("CU-367 critère 5 : explication écrite d'un refus, déposée une seule fois dans « Mes documents »")
	void explicationEcrite() {
		DemandeCredit refusee = existante("DEMANDEE");
		refusee.retenir(new BudgetCliente.Budget(new BigDecimal("2400"), new BigDecimal("900"), new BigDecimal("180")),
				new BigDecimal("192.85"), new BigDecimal("53.04"), new BigDecimal("35"), "AUCUN_INCIDENT");
		refusee.refuser(DecisionCredit.CAPACITE_INSUFFISANTE, MAINTENANT.toOffsetDateTime());

		var demande = service.expliquer(JETON, SIMULATION);
		service.expliquer(JETON, SIMULATION);

		assertThat(demande.explicationDemandee()).isTrue();
		ArgumentCaptor<NouveauDocument> document = ArgumentCaptor.forClass(NouveauDocument.class);
		verify(documents).conserver(org.mockito.ArgumentMatchers.eq(CLIENTE), document.capture());
		assertThat(document.getValue().type()).isEqualTo(TypeDocument.EXPLICATION_REFUS_CREDIT);
		assertThat(document.getValue().titre()).isEqualTo("Explication du refus de votre demande de crédit");
		assertThat(document.getValue().livretAId()).isNull();
		assertThat(document.getValue().contenu())
				.contains("Motif : Capacité de remboursement insuffisante.")
				.contains("prêt personnel de 10 000,00 € sur 60 mois")
				.contains("Votre taux d'endettement calculé est de 53,0 % ; le seuil appliqué par Hi-Tech Bank est de 35,0 %.")
				.contains("revenus nets 2 400,00 € ; loyer ou crédit immobilier 900,00 € ; crédits en cours 180,00 €"
						+ " ; nouvelle mensualité 192,85 €");
	}

	@Test
	@DisplayName("CU-367 : pas d'explication pour une demande acceptée ou inexistante")
	void explicationImpossible() {
		assertThatThrownBy(() -> service.expliquer(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class)
				.hasMessage(DemandeCreditCliente.EXPLICATION_IMPOSSIBLE);
		existante("DEMANDEE").accepter(MAINTENANT.toOffsetDateTime());
		assertThatThrownBy(() -> service.expliquer(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class);
		verify(documents, never()).conserver(any(), any());
	}

	@Test
	@DisplayName("CU-367 : courrier d'un refus « Montant hors cadre » et d'un incident de paiement")
	void courriers() {
		DemandeCredit horsCadre = new DemandeCredit(CLIENTE, SIMULATION, new BigDecimal("80000"), 60, "REFUSEE",
				"Montant hors cadre", MAINTENANT.toOffsetDateTime());
		assertThat(ExplicationRefusCredit.texte(horsCadre))
				.contains("Décision du 15/12/2026 : demande refusée.")
				.contains("compris entre 200,00 € et 75 000,00 €").doesNotContain("taux d'endettement calculé");

		DemandeCredit incident = existante("DEMANDEE");
		incident.retenir(new BudgetCliente.Budget(new BigDecimal("3200"), new BigDecimal("700"), BigDecimal.ZERO),
				new BigDecimal("192.85"), new BigDecimal("27.90"), new BigDecimal("35"), "INCIDENT_DE_PAIEMENT");
		incident.refuser(DecisionCredit.INCIDENT, MAINTENANT.toOffsetDateTime());
		assertThat(ExplicationRefusCredit.texte(incident)).contains("a fait apparaître un incident de paiement");
	}

	@Test
	@DisplayName("Fiche d'information non lue : demande impossible")
	void ficheNonLue() {
		when(fiches.estLue(CLIENTE, SIMULATION)).thenReturn(false);

		assertThatThrownBy(() -> service.demander(JETON, SIMULATION, null)).isInstanceOf(DemandeImpossible.class)
				.hasMessage("Cochez « J'ai lu la fiche d'information » avant de faire votre demande.");
		verify(demandes, never()).save(any());
	}

	@Test
	@DisplayName("Situation financière absente ou de plus de 12 mois : à déclarer, avec le lien vers le formulaire")
	void situationADeclarer() {
		when(budgets.budget(CLIENTE)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.preparer(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class)
				.hasMessage("Déclarez vos revenus et vos charges avant de faire votre demande.")
				.extracting(e -> ((DemandeImpossible) e).getLien()).isEqualTo("situation-financiere");
		assertThatThrownBy(() -> service.demander(JETON, SIMULATION, null)).isInstanceOf(DemandeImpossible.class);
		verify(demandes, never()).save(any());
	}

	@Test
	@DisplayName("Simulation d'une autre cliente ou inconnue : introuvable")
	void autreCliente() {
		when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(UUID.randomUUID(), "10000.00")));
		assertThatThrownBy(() -> service.demander(JETON, SIMULATION, null)).isInstanceOf(SimulationIntrouvable.class);
		when(simulations.findById(SIMULATION)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.preparer(JETON, SIMULATION)).isInstanceOf(SimulationIntrouvable.class);
	}

	@Test
	@DisplayName("CU-368 : offre préparée dès l'acceptation, et pour une demande acceptée avant cette version")
	void offreALAcceptation() {
		when(decisions.decider(any(), any(), any(), any())).thenAnswer(appel -> {
			((DemandeCredit) appel.getArgument(0)).accepter(MAINTENANT.toOffsetDateTime());
			return true;
		});
		OffresPret.Offre offre = new OffresPret.Offre("Envoyée", new BigDecimal("10000"), 60, null, null, null, null,
				null, null, null, null, null, "v", null, null, null);
		when(offres.vue(any(DemandeCredit.class))).thenReturn(Optional.of(offre));

		var demande = service.demander(JETON, SIMULATION, null);

		DemandeCredit d = enregistree();
		SimulationCredit s = simulations.findById(SIMULATION).orElseThrow();
		verify(offres).preparer(d, s);
		assertThat(demande.offre()).isSameAs(offre);

		existante("DEMANDEE").accepter(MAINTENANT.toOffsetDateTime());
		service.demander(JETON, SIMULATION, null);
		verify(offres, org.mockito.Mockito.times(2)).preparer(any(), any());

		existante("DEMANDEE").refuser(DecisionCredit.CAPACITE_INSUFFISANTE, MAINTENANT.toOffsetDateTime());
		service.demander(JETON, SIMULATION, null);
		verify(offres, org.mockito.Mockito.times(2)).preparer(any(), any());
	}

	@Test
	@DisplayName("Interrupteur « simulateur-credit » désactivé : bientôt disponible")
	void interrupteur() {
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, false));
		assertThatThrownBy(() -> service.demander(JETON, SIMULATION, null)).isInstanceOf(DemandeRefusee.class)
				.extracting(e -> ((DemandeRefusee) e).getStatut()).isEqualTo(HttpStatus.CONFLICT);
	}

}
