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
	private final DemandeCreditCliente service = new DemandeCreditCliente(comptes, simulations, demandes, fiches,
			budgets, dateMetier, fonctionnalites);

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

		assertThatThrownBy(() -> service.demander(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class)
				.hasMessage("Pour demander un crédit, vous devez d'abord avoir un compte courant ouvert.");
		assertThatThrownBy(() -> service.preparer(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class);
		verify(demandes, never()).save(any());
	}

	@Test
	@DisplayName("Critère 2 : montant et durée de la simulation enregistrés au statut « Demandée », date et heure de Paris")
	void critere2() {
		assertThat(service.preparer(JETON, SIMULATION)).isEmpty();

		var demande = service.demander(JETON, SIMULATION);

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
					fonctionnalites).demander(JETON, SIMULATION);

			assertThat(demande.statut()).isEqualTo("Refusée");
			assertThat(demande.motif()).isEqualTo("Montant hors cadre");
		}
	}

	@Test
	@DisplayName("Les bornes 200 € et 75 000 € sont dans le cadre")
	void bornes() {
		when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(CLIENTE, "75000.00")));
		assertThat(service.demander(JETON, SIMULATION).statut()).isEqualTo("Demandée");
	}

	@Test
	@DisplayName("Une seule demande par simulation : la redemander renvoie celle déjà faite")
	void uneSeuleDemande() {
		DemandeCredit existante = new DemandeCredit(CLIENTE, SIMULATION, new BigDecimal("10000.00"), 60, "DEMANDEE",
				null, MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(existante, "id", 7L);
		when(demandes.findBySimulationIdAndCustomerId(SIMULATION, CLIENTE)).thenReturn(Optional.of(existante));
		when(fiches.estLue(CLIENTE, SIMULATION)).thenReturn(false);

		assertThat(service.preparer(JETON, SIMULATION)).map(DemandeCreditCliente.Demande::statut).contains("Demandée");
		assertThat(service.demander(JETON, SIMULATION).montant()).isEqualByComparingTo("10000");
		verify(demandes, never()).save(any());
	}

	@Test
	@DisplayName("Fiche d'information non lue : demande impossible")
	void ficheNonLue() {
		when(fiches.estLue(CLIENTE, SIMULATION)).thenReturn(false);

		assertThatThrownBy(() -> service.demander(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class)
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
		assertThatThrownBy(() -> service.demander(JETON, SIMULATION)).isInstanceOf(DemandeImpossible.class);
		verify(demandes, never()).save(any());
	}

	@Test
	@DisplayName("Simulation d'une autre cliente ou inconnue : introuvable")
	void autreCliente() {
		when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(UUID.randomUUID(), "10000.00")));
		assertThatThrownBy(() -> service.demander(JETON, SIMULATION)).isInstanceOf(SimulationIntrouvable.class);
		when(simulations.findById(SIMULATION)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.preparer(JETON, SIMULATION)).isInstanceOf(SimulationIntrouvable.class);
	}

	@Test
	@DisplayName("Interrupteur « simulateur-credit » désactivé : bientôt disponible")
	void interrupteur() {
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, false));
		assertThatThrownBy(() -> service.demander(JETON, SIMULATION)).isInstanceOf(DemandeRefusee.class)
				.extracting(e -> ((DemandeRefusee) e).getStatut()).isEqualTo(HttpStatus.CONFLICT);
	}

}
