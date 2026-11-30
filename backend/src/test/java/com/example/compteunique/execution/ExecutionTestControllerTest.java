package com.example.compteunique.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.ChargementCatalogue;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;
import com.example.compteunique.execution.ExecutionDesOrdres.Jambe;
import com.example.compteunique.execution.ExecutionTestController.ScenarioDemande;
import com.example.compteunique.execution.ExecutionTestController.ScenarioInvalide;
import com.example.compteunique.execution.OrdreNet.ReponseNet;
import com.example.compteunique.execution.OrdreNonExecute.Resultat;
import com.example.compteunique.ordres.SuiviOrdres.OrdreAExecuter;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.recette.JournalRecette;

// CU-377 : page de test /test/execution (routes du backend) et bouchon de la société de gestion.
class ExecutionTestControllerTest {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 2);
	private static final OffsetDateTime LE = OffsetDateTime.of(2026, 12, 2, 1, 0, 0, 0, ZoneOffset.UTC);

	private final DepotsExecution base = new DepotsExecution();
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final ChargementCatalogue catalogue = mock(ChargementCatalogue.class);
	private final BouchonSocieteDeGestion bouchon = new BouchonSocieteDeGestion(base.scenarios, dateMetier, true);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final ExecutionTestController routes = new ExecutionTestController(base.jours, base.nets, base.executions,
			base.nonExecutes, base.enAttente, bouchon, catalogue, dateMetier, journal, true);

	@BeforeEach
	void date() {
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(dateMetier.maintenant()).thenReturn(LE.atZoneSameInstant(DateMetier.PARIS));
	}

	@Test
	@DisplayName("État : exécutions du jour avec ordres exécutés, rejetés ou en cours, ordres nets et arbitrages en "
			+ "attente de décision")
	void etat() {
		assertThat(routes.etat().executeeAujourdhui()).isFalse();
		OrdreAExecuter ordre = new OrdreAExecuter(UUID.randomUUID(), "AV-TEST-0001", TypeOrdre.ARBITRAGE, "UC1", "UC2",
				new BigDecimal("2000"), null, JOUR, new BigDecimal("1980.00"), JOUR);
		base.jours.ouvrir(JOUR, UUID.randomUUID(), LE);
		ExecutionDuJour jour = base.baseJours.get(JOUR);
		assertThat(routes.etat().jours().getFirst().fin()).isNull();
		jour.terminer(1, 1, 0, LE);
		base.nets.save(new OrdreNet(1L, "UC1", Sens.ACHAT, BigDecimal.TEN, LE, ReponseNet.ACCEPTE, null));
		base.executions.save(new ExecutionOrdre(UUID.randomUUID(), 1L,
				new Jambe(ordre, Sens.ACHAT, "UC1", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN, JOUR, JOUR),
				Produit.AV, 1L, UUID.randomUUID(), LE));
		base.nonExecutes.save(new OrdreNonExecute(1L, ordre, Resultat.REJETE, "motif"));
		base.enAttente.save(new ArbitrageEnAttente(ordre, "Support suspendu", LE));

		var etat = routes.etat();

		assertThat(etat.executeeAujourdhui()).isTrue();
		assertThat(etat.dateMetier()).isEqualTo(JOUR);
		assertThat(etat.jours()).singleElement().satisfies(j -> {
			assertThat(j.debut().getHour()).isEqualTo(2);
			assertThat(j.executes()).isEqualTo(1);
			assertThat(j.nets()).singleElement().satisfies(n -> assertThat(n.reponse()).isEqualTo("ACCEPTE"));
			assertThat(j.ordres()).singleElement().satisfies(o -> assertThat(o.produit()).isEqualTo("AV"));
			assertThat(j.nonExecutes()).singleElement().satisfies(n -> assertThat(n.resultat()).isEqualTo("REJETE"));
		});
		assertThat(etat.enAttente()).singleElement()
				.satisfies(a -> assertThat(a.montant()).isEqualByComparingTo("1980"));
	}

	@Test
	@DisplayName("Lancer la chaîne : « catalogue mis à jour » est publié pour la date métier du jour")
	void lancer() {
		routes.lancer();
		verify(catalogue).publierMisAJour();
		verify(journal).enregistrer("/test/execution", "Exécution des ordres du 2026-12-02", null, "lancée");
		assertThat(routes.etat().suspendue()).isFalse();
		ExecutionTestController suspendue = new ExecutionTestController(base.jours, base.nets, base.executions,
				base.nonExecutes, base.enAttente, bouchon, catalogue, dateMetier, mock(JournalRecette.class), false);
		assertThat(suspendue.etat().suspendue()).isTrue();
		assertThatThrownBy(suspendue::lancer).isInstanceOf(ExecutionTestController.ChaineSuspendue.class);
		assertThat(suspendue.suspendue(new ExecutionTestController.ChaineSuspendue()).getStatusCode().value())
				.isEqualTo(409);
		verify(catalogue).publierMisAJour();
	}

	@Test
	@DisplayName("D8 : le scénario de la société de gestion est enregistré en base ; acceptation par défaut ; refus clair "
			+ "d'un scénario invalide")
	void scenario() {
		assertThat(routes.scenario().reponse()).isEqualTo(ReponseSimulee.ACCEPTATION);
		assertThat(routes.choisir(new ScenarioDemande(ReponseSimulee.SUPPORT_SUSPENDU, "qz0000000017")).codeIsin())
				.isEqualTo("QZ0000000017");
		assertThat(bouchon.estSuspendu("QZ0000000017")).isTrue();
		assertThat(bouchon.estSuspendu("QZ0000000025")).isFalse();
		assertThat(routes.choisir(new ScenarioDemande(ReponseSimulee.SUPPORT_SUSPENDU, " ")).codeIsin()).isNull();
		assertThat(bouchon.estSuspendu("QZ0000000025")).isTrue();
		assertThatThrownBy(() -> routes.choisir(new ScenarioDemande(null, null))).isInstanceOf(ScenarioInvalide.class);
		assertThatThrownBy(() -> routes.choisir(new ScenarioDemande(ReponseSimulee.ACCEPTATION, "x".repeat(13))))
				.isInstanceOf(ScenarioInvalide.class);
		assertThat(routes.invalide(new ScenarioInvalide()).getStatusCode().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("En preprod et prod (EXECUTION_SIMULEE=false) : la page n'existe pas et le scénario n'est jamais lu")
	void absenteEnProduction() {
		routes.choisir(new ScenarioDemande(ReponseSimulee.SUPPORT_SUSPENDU, null));
		BouchonSocieteDeGestion production = new BouchonSocieteDeGestion(base.scenarios, dateMetier, false);
		assertThat(production.estSuspendu("QZ0000000017")).isFalse();
		assertThat(production.transmettre("QZ0000000017", Sens.ACHAT, BigDecimal.ONE).acceptee()).isTrue();
		ConditionalOnProperty condition = ExecutionTestController.class.getAnnotation(ConditionalOnProperty.class);
		assertThat(condition.name()).containsExactly("app.test.execution-simulee");
		assertThat(condition.havingValue()).isEqualTo("true");
	}

}
