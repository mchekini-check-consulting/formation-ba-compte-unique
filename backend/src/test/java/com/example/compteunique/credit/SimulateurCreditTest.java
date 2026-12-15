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
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.BudgetCliente.Budget;
import com.example.compteunique.credit.SimulateurCredit.Demande;
import com.example.compteunique.credit.SimulateurCredit.SimulationRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-355 : critères d'acceptation du simulateur de crédit. Critère 7 (relire la fiche d'information) : chaque calcul
// est une nouvelle simulation enregistrée ; la fiche elle-même viendra avec CU-357.
class SimulateurCreditTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, DateMetier.PARIS);

	private final CompteService comptes = mock(CompteService.class);
	private final TauxCredit taux = mock(TauxCredit.class);
	private final TauxUsure usure = mock(TauxUsure.class);
	private final BudgetCliente budgets = mock(BudgetCliente.class);
	private final SimulationCreditRepository simulations = mock(SimulationCreditRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final SimulateurCredit simulateur = new SimulateurCredit(comptes, taux, usure, budgets, simulations,
			dateMetier, fonctionnalites, new BigDecimal("35"));

	@BeforeEach
	void contexte() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(taux.enVigueur()).thenReturn(new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30")));
		when(usure.enVigueur()).thenReturn(new BigDecimal("8.00"));
		when(budgets.budget(CLIENTE)).thenReturn(Optional.empty());
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, true));
		when(simulations.save(any())).thenAnswer(appel -> {
			SimulationCredit s = appel.getArgument(0);
			ReflectionTestUtils.setField(s, "id", 41L);
			return s;
		});
	}

	@Test
	@DisplayName("Critère 1 : 10 000 € sur 60 mois affiche mensualité, TAEG, coût total ; la simulation est enregistrée")
	void critere1() {
		var r = simulateur.simuler(JETON, new Demande(new BigDecimal("10000"), 60));

		assertThat(r.id()).isEqualTo(41L);
		assertThat(r.mensualite()).isEqualByComparingTo("193.51");
		assertThat(r.taegPct()).isEqualByComparingTo("6.21");
		assertThat(r.coutTotal()).isEqualByComparingTo("1610.60");
		assertThat(r.simuleeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		verify(simulations).save(any(SimulationCredit.class));
	}

	@Test
	@DisplayName("Critère 2 : 150 € est refusé avec le message de la story ; rien n'est enregistré")
	void critere2() {
		for (String montant : new String[] { "150", "199.99", "75000.01", "500.123" }) {
			assertThatThrownBy(() -> simulateur.simuler(JETON, new Demande(new BigDecimal(montant), 60)))
					.isInstanceOfSatisfying(SimulationRefusee.class, e -> assertThat(e.getChamps())
							.containsExactly(Map.entry("montant", "Le montant doit être compris entre 200 € et 75 000 €")));
		}
		verify(simulations, never()).save(any());
	}

	@Test
	@DisplayName("Critère 3 : 3 mois ou moins refusé ; plus de 84 mois refusé (BA, 14/12/2026)")
	void critere3() {
		for (Integer duree : new Integer[] { 3, 1, 0, null }) {
			assertThatThrownBy(() -> simulateur.simuler(JETON, new Demande(new BigDecimal("1000"), duree)))
					.isInstanceOfSatisfying(SimulationRefusee.class, e -> assertThat(e.getChamps())
							.containsExactly(Map.entry("dureeMois", "La durée doit être supérieure à 3 mois")));
		}
		assertThatThrownBy(() -> simulateur.simuler(JETON, new Demande(new BigDecimal("1000"), 85)))
				.isInstanceOfSatisfying(SimulationRefusee.class, e -> assertThat(e.getChamps())
						.containsExactly(Map.entry("dureeMois", "La durée ne doit pas dépasser 84 mois")));
		assertThat(simulateur.simuler(JETON, new Demande(new BigDecimal("1000"), 4)).dureeMois()).isEqualTo(4);
		assertThat(simulateur.simuler(JETON, new Demande(new BigDecimal("1000"), 84)).dureeMois()).isEqualTo(84);
	}

	@Test
	@DisplayName("Montant et durée faux en même temps, ou demande vide : un message par champ")
	void deuxChampsFaux() {
		assertThatThrownBy(() -> simulateur.simuler(JETON, new Demande(null, 2)))
				.isInstanceOfSatisfying(SimulationRefusee.class, e -> assertThat(e.getChamps()).containsOnlyKeys("montant", "dureeMois"));
		assertThatThrownBy(() -> simulateur.simuler(JETON, null))
				.isInstanceOfSatisfying(SimulationRefusee.class, e -> assertThat(e.getChamps()).containsOnlyKeys("montant", "dureeMois"));
	}

	@Test
	@DisplayName("Critère 4 : le résultat précise qu'il est indicatif, que l'assurance est dans le TAEG et que la "
			+ "décision dépend de la capacité de remboursement")
	void critere4() {
		var r = simulateur.simuler(JETON, new Demande(new BigDecimal("10000"), 60));

		assertThat(r.information()).contains("indicatif", "assurance emprunteur est incluse dans le TAEG",
				"capacité de remboursement");
		assertThat(simulateur.conditions(JETON).information()).isEqualTo(r.information());
	}

	@Test
	@DisplayName("Critères 5 et 6 : budget repris du dossier, taux d'endettement selon CU-367 et seuil de 35 %")
	void critere6AvecBudget() {
		when(budgets.budget(CLIENTE)).thenReturn(Optional.of(new Budget(new BigDecimal("2500"), new BigDecimal("600"),
				new BigDecimal("100"))));

		var r = simulateur.simuler(JETON, new Demande(new BigDecimal("10000"), 60));

		assertThat(r.tauxEndettementPct()).isEqualByComparingTo("35.74");
		assertThat(r.seuilEndettementPct()).isEqualByComparingTo("35");
		assertThat(simulateur.conditions(JETON).budgetConnu()).isTrue();
	}

	@Test
	@DisplayName("Option A : sans revenus ni charges connus (CU-363), le taux d'endettement reste à calculer")
	void sansBudget() {
		var r = simulateur.simuler(JETON, new Demande(new BigDecimal("10000"), 60));

		assertThat(r.tauxEndettementPct()).isNull();
		var conditions = simulateur.conditions(JETON);
		assertThat(conditions.budgetConnu()).isFalse();
		assertThat(conditions.tauxNominalPct()).isEqualByComparingTo("5.50");
		assertThat(conditions.dureeMax()).isEqualTo(84);
		assertThat(new BudgetNonDeclare().budget(CLIENTE)).isEmpty();
	}

	@Test
	@DisplayName("Un TAEG au-dessus du taux d'usure (CU-374) : simulation refusée, rien n'est enregistré")
	void auDessusDeLUsure() {
		when(usure.enVigueur()).thenReturn(new BigDecimal("6.00"));

		assertThatThrownBy(() -> simulateur.simuler(JETON, new Demande(new BigDecimal("10000"), 60)))
				.isInstanceOfSatisfying(SimulationRefusee.class, e -> {
					assertThat(e.getMessage()).isEqualTo(
							"Ce crédit ne peut pas être proposé : son TAEG (6,21 %) dépasse le taux d'usure (6,00 %).");
					assertThat(e.getChamps()).isEmpty();
				});
		verify(simulations, never()).save(any());
	}

	@Test
	@DisplayName("Interrupteur désactivé : 409 ; sans session : refus de connexion")
	void accesRefuse() {
		when(fonctionnalites.etats()).thenReturn(Map.of());
		assertThatThrownBy(() -> simulateur.conditions(JETON)).isInstanceOfSatisfying(DemandeRefusee.class,
				e -> assertThat(e.getStatut()).isEqualTo(HttpStatus.CONFLICT));

		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, true));
		when(comptes.compteCourant(null)).thenThrow(new ClienteNonConnecteeException());
		assertThatThrownBy(() -> simulateur.simuler(null, new Demande(new BigDecimal("1000"), 12)))
				.isInstanceOf(ClienteNonConnecteeException.class);
	}

	@Test
	@DisplayName("Réponses HTTP : 400 avec champs, 422 au-dessus de l'usure, 409, 401, 404")
	void reponses() {
		var controleur = new SimulateurCreditController(simulateur);

		var champs = controleur.refusee(new SimulationRefusee("Vérifiez", Map.of("montant", "x")));
		assertThat(champs.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(champs.getBody().champs()).containsKey("montant");
		assertThat(controleur.refusee(new SimulationRefusee("usure", Map.of())).getStatusCode())
				.isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(controleur.refus(new DemandeRefusee(HttpStatus.CONFLICT, "bientôt")).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(controleur.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(controleur.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(controleur.conditions(JETON).montantMax()).isEqualByComparingTo("75000");
		assertThat(controleur.simuler(JETON, new Demande(new BigDecimal("10000"), 60)).mensualite())
				.isEqualByComparingTo("193.51");
	}

}
