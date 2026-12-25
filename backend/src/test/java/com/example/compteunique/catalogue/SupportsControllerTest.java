package com.example.compteunique.catalogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.SupportsEligibles.SupportEligible;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.conformite.Controle;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilClientService.Etat;
import com.example.compteunique.profil.ProfilClientService.Statut;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.souscription.SouscriptionService;
import com.example.compteunique.recette.JournalRecette;

// CU-412 (CAT-01B) : route GET /catalogue/supports de la cliente connectée (l'écran « Supports disponibles »).
class SupportsControllerTest {

	private static final SupportEligible SCPI = new SupportEligible("QZ0000000751", "SCPI Bureaux Europe", "SCPI", 3,
			new BigDecimal("1.60"), new BigDecimal("773.32"), LocalDate.of(2026, 11, 1), true, null, "Hebdomadaire");

	private final SupportsEligibles eligibles = mock(SupportsEligibles.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final Adequation adequation = mock(Adequation.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final ControleConformite conformite = mock(ControleConformite.class);
	private final SouscriptionService souscriptions = mock(SouscriptionService.class);
	private final SupportsController routes = new SupportsController(eligibles, profils, new SimulationSupports(), adequation,
			catalogue, conformite, souscriptions);

	@BeforeEach
	void sansCorrespondance() {
		when(conformite.controlerProposition(any(), any(), any())).thenReturn(new Verdict(Controle.Statut.VALIDE, null));
	}

	private void profil(Statut statut, String profilInvestisseur) {
		ProfilKyc profil = mock(ProfilKyc.class);
		when(profil.getProfilInvestisseur()).thenReturn(profilInvestisseur);
		when(profils.etat("jeton")).thenReturn(new Etat(statut, Optional.of(profil)));
	}

	@Test
	@DisplayName("Critère 4 : profil validé prudent, PER : la route renvoie les supports du service, avec les frais du "
			+ "contrat et le profil")
	void profilValide() {
		profil(Statut.VALIDE, "PRUDENT");
		when(eligibles.lister(Produit.PER, "PRUDENT")).thenReturn(List.of(SCPI));
		when(eligibles.fraisContrat(Produit.PER)).thenReturn(new BigDecimal("0.50"));

		var vue = routes.supports("jeton", "PER", false);

		assertThat(vue.profilValide()).isTrue();
		assertThat(vue.profilInvestisseur()).isEqualTo("PRUDENT");
		assertThat(vue.fraisContratPct()).isEqualByComparingTo("0.50");
		assertThat(vue.supports()).containsExactly(SCPI);
		assertThat(vue.message()).isNull();
		// CU-348 : la proposition est tracée dans un rapport d'adéquation (profil utilisé, supports proposés).
		verify(adequation).rapporter(null, Produit.PER, "PRUDENT", List.of(SCPI));
	}

	@Test
	@DisplayName("Critère 9 : profil « à revalider » (ou « à compléter ») : aucune unité de compte, message avec le "
			+ "lien vers le questionnaire")
	void profilNonValide() {
		for (Statut statut : List.of(Statut.A_REVALIDER, Statut.A_COMPLETER)) {
			profil(statut, "DYNAMIQUE");

			var vue = routes.supports("jeton", "AV", false);

			assertThat(vue.profilValide()).isFalse();
			assertThat(vue.supports()).isEmpty();
			assertThat(vue.message()).isEqualTo("Votre profil doit être validé pour investir en unités de compte");
		}
		when(profils.etat("jeton")).thenReturn(new Etat(Statut.A_COMPLETER, Optional.empty()));
		assertThat(routes.supports("jeton", "AV", false).profilInvestisseur()).isNull();
		verify(eligibles, never()).lister(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}

	@Test
	@DisplayName("CU-417 critère 11 : en test, la liste des supports simulée indisponible répond 503 sans liste ; "
			+ "revenue disponible, elle répond normalement")
	void serviceIndisponibleSimule() {
		SimulationSupports simulation = new SimulationSupports();
		SupportsController avecSimulation = new SupportsController(eligibles, profils, simulation, adequation, catalogue,
				conformite, souscriptions);
		profil(Statut.VALIDE, "PRUDENT");
		when(eligibles.lister(Produit.PER, "PRUDENT")).thenReturn(List.of(SCPI));

		simulation.indisponible(true);
		assertThatThrownBy(() -> avecSimulation.supports("jeton", "PER", false))
				.isInstanceOf(SupportsController.ListeIndisponible.class);
		assertThat(avecSimulation.indisponible().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(avecSimulation.indisponible().getBody().message())
				.isEqualTo("La liste des supports est momentanément indisponible");

		simulation.indisponible(false);
		assertThat(avecSimulation.supports("jeton", "PER", false).supports()).containsExactly(SCPI);
	}

	@Test
	@DisplayName("CU-417 : page de test, l'interrupteur « liste des supports indisponible » se lit et se change")
	void interrupteurDeTest() {
		SimulationSupports simulation = new SimulationSupports();
		CatalogueTestController routes = new CatalogueTestController(mock(ChargementCatalogue.class),
				mock(CatalogueService.class), simulation, new SimulationBatch(), mock(JournalRecette.class));

		assertThat(routes.simulationSupports().indisponible()).isFalse();
		assertThat(routes.simulerSupports(new CatalogueTestController.Simulation(true)).indisponible()).isTrue();
		assertThat(simulation.estIndisponible()).isTrue();
	}

	@Test
	@DisplayName("Produit inconnu : 400 ; cliente non connectée : 401 (renvoi vers la connexion)")
	void refus() {
		assertThatThrownBy(() -> routes.supports("jeton", "LIVRET", false)).isInstanceOf(SupportsController.ProduitInconnu.class);
		assertThat(routes.produitInconnu().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		when(profils.etat(null)).thenThrow(new ClienteNonConnecteeException());
		assertThatThrownBy(() -> routes.supports(null, "PER", false)).isInstanceOf(ClienteNonConnecteeException.class);
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}


	@Test
	@DisplayName("Lot 6 : courbe de la valeur liquidative d'un support, de la plus ancienne à la plus récente")
	void historique() {
		profil(Statut.VALIDE, "PRUDENT");
		when(catalogue.historiqueVl("QZ0000000751")).thenReturn(List.of(
				new CatalogueService.ValeurLiquidative(LocalDate.of(2026, 11, 2), new BigDecimal("774"), "f2.csv"),
				new CatalogueService.ValeurLiquidative(LocalDate.of(2026, 11, 1), new BigDecimal("773.32"), "f1.csv")));

		assertThat(routes.historique("jeton", "QZ0000000751")).extracting(SupportsController.PointVl::dateVl)
				.containsExactly(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2));
	}

	@Test
	@DisplayName("Lot 6 : courbe sans session : 401, rien n'est lu")
	void historiqueSansSession() {
		when(profils.etat(null)).thenThrow(new ClienteNonConnecteeException());

		assertThatThrownBy(() -> routes.historique(null, "QZ0000000751")).isInstanceOf(ClienteNonConnecteeException.class);
		verify(catalogue, never()).historiqueVl("QZ0000000751");
	}

	@Test
	@DisplayName("CU-494 : cliente PPE, aucune proposition ni rapport, message « en cours de validation »")
	void ppeSansProposition() {
		profil(Statut.VALIDE, "PRUDENT");
		when(conformite.controlerProposition(any(), any(), any())).thenReturn(
				new Verdict(Controle.Statut.ATTENTE_RESPONSABLE, ControleConformite.EN_COURS_DE_VALIDATION));

		var vue = routes.supports("jeton", "PER", false);

		assertThat(vue.profilValide()).isTrue();
		assertThat(vue.supports()).isEmpty();
		assertThat(vue.message()).isEqualTo("Votre demande est en cours de validation. Vous serez informée de la décision.");
		verify(adequation, never()).rapporter(any(), any(), any(), any());
		verify(eligibles, never()).lister(any(), any());
	}

	@Test
	@DisplayName("CU-705 : liste du tunnel : contrôle de la souscription en cours ; page des supports : contrôle du produit")
	void controleDeLaSouscription() {
		profil(Statut.VALIDE, "PRUDENT");
		when(souscriptions.porteeDesSupports("jeton", Produit.AV)).thenReturn(9L);

		routes.supports("jeton", "AV", true);
		org.mockito.Mockito.verify(conformite).controlerProposition(any(), org.mockito.ArgumentMatchers.eq(Produit.AV),
				org.mockito.ArgumentMatchers.eq(9L));

		routes.supports("jeton", "AV", false);
		org.mockito.Mockito.verify(conformite).controlerProposition(any(), org.mockito.ArgumentMatchers.eq(Produit.AV),
				org.mockito.ArgumentMatchers.isNull());
	}

}
