package com.example.compteunique.execution;

import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.FE;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.UC;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.UC2;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.demande;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.tout;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.arbitrage.Arbitrages.ArbitrageSuivi;
import com.example.compteunique.arbitrage.Arbitrages.Vue;
import com.example.compteunique.arbitrage.ArbitragesEnMemoire;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;
import com.example.compteunique.execution.BouchonSocieteDeGestion.Scenario;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.ordres.OrdresEnMemoire;

// AV-08 (CU-339) et PER-12 (CU-319) : un arbitrage demandé par la cliente, exécuté par la vraie chaîne de nuit
// (ExecutionDesOrdres, non modifiée), puis lu dans « Mes arbitrages » ; assurance vie et PER.
class ArbitragesExecutionTest {

	private static final LocalDate LUNDI = LocalDate.of(2026, 11, 30);
	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final LocalDate MERCREDI = LocalDate.of(2026, 12, 2);
	private static final LocalDate JEUDI = LocalDate.of(2026, 12, 3);

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final DepotsExecution base = new DepotsExecution();
	private final ModeDeGestion gestionExecution = mock(ModeDeGestion.class);
	private final BouchonSocieteDeGestion societe = new BouchonSocieteDeGestion(base.scenarios, ordres.dateMetier, true);
	private final ExecutionDesOrdres execution = new ExecutionDesOrdres(ordres.suivi, ordres.catalogue,
			ordres.positions, societe, gestionExecution, ordres.decimales, ordres.dateMetier, ordres.boite.evenements(),
			mock(AlertesEquipe.class), base.jours, base.nets, base.executions, base.nonExecutes, base.enAttente);
	private final ArbitragesEnMemoire arbitrages = new ArbitragesEnMemoire(ordres, new OrdresExecutes(base.executions));

	@BeforeEach
	void mardiMatin() {
		ordres.heure(MARDI, 10);
		ordres.vl(UC, LUNDI, "25.00");
		ordres.vl(UC2, LUNDI, "50.00");
		when(gestionExecution.produit(anyString())).thenReturn(Optional.empty());
	}

	private String contrat(Produit produit) {
		String numero = produit.name() + "-TEST-EXE1";
		arbitrages.contrat(numero, produit, ModeGestion.LIBRE);
		return numero;
	}

	private void nuit(LocalDate jour) {
		ordres.heure(jour, 2);
		execution.executer(jour, UUID.randomUUID());
	}

	private ArbitrageSuivi suivi(String contrat) {
		return arbitrages.service.duContrat(contrat).getFirst();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 1 : 2 000 € du fonds en euros vers une UC : 2 000 € quittent le fonds en euros et sont investis "
			+ "à la VL du jour d'exécution (80 parts à 25 €), sans frais ; suivi « exécuté », date de valeur")
	void critere1(Produit produit) {
		String contrat = contrat(produit);
		ordres.positions.enregistrerPositionTest(contrat, FE, new BigDecimal("5000"), null);
		arbitrages.demander(demande(contrat, FE, UC, "2000"));
		assertThat(suivi(contrat).statut()).isEqualTo("demandé");
		ordres.vl(UC, MARDI, "25.00");

		nuit(MERCREDI);

		assertThat(base.baseExecutions)
				.extracting(ExecutionOrdre::getSens, ExecutionOrdre::getCodeSupport, ExecutionOrdre::getMontant)
				.containsExactlyInAnyOrder(tuple(Sens.VENTE, FE, new BigDecimal("2000.00")),
						tuple(Sens.ACHAT, UC, new BigDecimal("2000.00")));
		assertThat(base.baseExecutions).filteredOn(e -> e.getSens() == Sens.ACHAT).singleElement()
				.satisfies(e -> assertThat(e.getNombreParts()).isEqualByComparingTo("80"));
		assertThat(suivi(contrat)).satisfies(s -> {
			assertThat(s.statut()).isEqualTo("exécuté");
			assertThat(s.montant()).isEqualByComparingTo("2000");
			assertThat(s.estimation()).isFalse();
			assertThat(s.dateValeur()).isEqualTo(MARDI);
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 2 : « Tout arbitrer » 1 000 € d'une UC vers le fonds en euros : les 40 parts sont vendues à la "
			+ "VL suivante et le montant obtenu (1 040 €) est crédité sur le fonds en euros ; il remplace l'estimation")
	void critere2(Produit produit) {
		String contrat = contrat(produit);
		ordres.positions.enregistrerPositionTest(contrat, UC, null, new BigDecimal("40"));
		arbitrages.demander(tout(contrat, UC, FE));
		assertThat(suivi(contrat).estimation()).isTrue();
		ordres.vl(UC, MARDI, "26.00");

		nuit(MERCREDI);

		assertThat(base.baseExecutions)
				.extracting(ExecutionOrdre::getSens, ExecutionOrdre::getCodeSupport, ExecutionOrdre::getMontant)
				.containsExactlyInAnyOrder(tuple(Sens.VENTE, UC, new BigDecimal("1040.00")),
						tuple(Sens.ACHAT, FE, new BigDecimal("1040.00")));
		assertThat(base.baseExecutions).filteredOn(e -> e.getSens() == Sens.VENTE).singleElement()
				.satisfies(e -> assertThat(e.getNombreParts()).isEqualByComparingTo("40"));
		assertThat(suivi(contrat)).satisfies(s -> {
			assertThat(s.statut()).isEqualTo("exécuté");
			assertThat(s.montant()).isEqualByComparingTo("1040");
			assertThat(s.estimation()).isFalse();
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 11 : 2 000 € entre deux UC, la vente rapporte 1 980 € : « en cours » (estimation remplacée par "
			+ "1 980 €), puis achat à la VL suivante pour 1 980 €, « exécuté »")
	void critere11(Produit produit) {
		String contrat = contrat(produit);
		ordres.positions.enregistrerPositionTest(contrat, UC, null, new BigDecimal("80"));
		Vue vue = arbitrages.demander(demande(contrat, UC, UC2, "2000"));
		assertThat(vue.estimation()).isTrue();
		ordres.vl(UC, MARDI, "24.75");

		nuit(MERCREDI);
		assertThat(suivi(contrat)).satisfies(s -> {
			assertThat(s.statut()).isEqualTo("en cours");
			assertThat(s.montant()).isEqualByComparingTo("1980");
			assertThat(s.estimation()).isFalse();
			assertThat(s.achatAVenir()).as("vente effectuée, achat à venir").isTrue();
		});

		ordres.vl(UC2, MERCREDI, "49.50");
		nuit(JEUDI);
		assertThat(base.baseExecutions).filteredOn(e -> e.getSens() == Sens.ACHAT).singleElement().satisfies(e -> {
			assertThat(e.getCodeSupport()).isEqualTo(UC2);
			assertThat(e.getMontant()).isEqualByComparingTo("1980");
			assertThat(e.getDateVl()).isEqualTo(MERCREDI);
		});
		assertThat(suivi(contrat)).satisfies(s -> {
			assertThat(s.statut()).isEqualTo("exécuté");
			assertThat(s.montant()).isEqualByComparingTo("1980");
			assertThat(s.dateValeur()).isEqualTo(MERCREDI);
			assertThat(s.achatAVenir()).isFalse();
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 12 : support d'arrivée suspendu avant la vente : « rejeté » avec son motif, et le montant redevient "
			+ "disponible sur le support de départ")
	void critere12(Produit produit) {
		String contrat = contrat(produit);
		ordres.positions.enregistrerPositionTest(contrat, UC, null, new BigDecimal("120"));
		arbitrages.demander(demande(contrat, UC, UC2, "1000"));
		assertThat(ordres.service.montantDisponible(contrat, UC)).isEqualByComparingTo("2000");
		ordres.vl(UC, MARDI, "25.00");
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC2));

		nuit(MERCREDI);

		assertThat(suivi(contrat)).satisfies(s -> {
			assertThat(s.statut()).isEqualTo("rejeté");
			assertThat(s.motif()).isEqualTo("Support d'arrivée suspendu par la société de gestion");
			assertThat(s.dateValeur()).isNull();
		});
		assertThat(ordres.service.montantDisponible(contrat, UC)).isEqualByComparingTo("3000");
		assertThat(base.baseExecutions).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Piège PO : support d'arrivée suspendu après la vente (en attente de décision) : « en cours », jamais "
			+ "« rejeté », sans motif")
	void enAttenteDeDecision(Produit produit) {
		String contrat = contrat(produit);
		ordres.positions.enregistrerPositionTest(contrat, UC, null, new BigDecimal("80"));
		arbitrages.demander(demande(contrat, UC, UC2, "2000"));
		ordres.vl(UC, MARDI, "24.75");
		nuit(MERCREDI);
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC2));
		ordres.vl(UC2, MERCREDI, "49.50");

		nuit(JEUDI);

		assertThat(base.baseEnAttente).hasSize(1);
		assertThat(suivi(contrat)).satisfies(s -> {
			assertThat(s.statut()).isEqualTo("en cours");
			assertThat(s.motif()).isNull();
			assertThat(s.montant()).isEqualByComparingTo("1980");
		});
	}

}
