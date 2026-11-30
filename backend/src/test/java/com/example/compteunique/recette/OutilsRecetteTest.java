package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.ScenariosControleController.Choix;
import com.example.compteunique.recette.ScenariosControleController.Scenario;

// Outils de recette : journal des modifications et résultat du prochain contrôle gel / PPE (CU-494).
class OutilsRecetteTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	private static final ZonedDateTime LE = ZonedDateTime.of(2026, 11, 30, 15, 0, 0, 0, DateMetier.PARIS);

	private final ModificationRepository modifications = mock(ModificationRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = new JournalRecette(modifications, dateMetier);
	private final ScenarioControleRepository base = mock(ScenarioControleRepository.class);
	private final CompteService comptes = mock(CompteService.class);

	private ScenariosControle scenarios(boolean actifs) {
		when(dateMetier.maintenant()).thenReturn(LE);
		when(comptes.identifiantMasque(CLIENTE)).thenReturn("•••••120");
		return new ScenariosControle(base, comptes, journal, dateMetier, actifs);
	}

	private Modification derniere() {
		ArgumentCaptor<Modification> m = ArgumentCaptor.forClass(Modification.class);
		verify(modifications, org.mockito.Mockito.atLeastOnce()).save(m.capture());
		return m.getValue();
	}

	@Test
	@DisplayName("Journal : date, page, objet, valeur avant et après ; une valeur trop longue est coupée")
	void journalDesModifications() {
		when(dateMetier.maintenant()).thenReturn(LE);
		journal.enregistrer("/test/parametres", "Quota", 4, "x".repeat(400));

		Modification ligne = derniere();
		assertThat(ligne.getModifieeLe()).isEqualTo(LE.toOffsetDateTime());
		assertThat(ligne.getAvant()).isEqualTo("4");
		assertThat(ligne.getApres()).hasSize(300);
		journal.enregistrer("/test/x", "Objet", null, null);
		assertThat(derniere().getAvant()).isNull();

		when(modifications.findTop100ByOrderByIdDesc()).thenReturn(List.of(ligne));
		assertThat(new JournalRecetteController(journal).journal()).singleElement().satisfies(l -> {
			assertThat(l.page()).isEqualTo("/test/parametres");
			assertThat(l.objet()).isEqualTo("Quota");
		});
	}

	@Test
	@DisplayName("CU-494 : résultat choisi par identifiant de cliente, journalisé sans donnée personnelle, consommé une seule fois")
	void scenarioParCliente() {
		ScenariosControle service = scenarios(true);
		ScenariosControleController routes = new ScenariosControleController(service, comptes);
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteParIdentifiant("29559120")).thenReturn(compte);

		assertThat(routes.lire("29559120").resultat()).isEqualTo(ResultatControleTest.NORMAL);
		assertThat(routes.choisir(new Choix("29559120", ResultatControleTest.PPE)).getBody())
				.isEqualTo(new Scenario(ResultatControleTest.PPE));
		assertThat(derniere().getObjet()).contains("•••••120").doesNotContain("29559120");
		assertThat(derniere().getApres()).isEqualTo("PPE");

		when(base.findById(CLIENTE)).thenReturn(
				Optional.of(new ScenarioControle(CLIENTE, ResultatControleTest.PPE, LE.toOffsetDateTime())));
		assertThat(service.lire(CLIENTE)).contains(ResultatControleTest.PPE);
		service.consommer(CLIENTE);
		verify(base).deleteById(CLIENTE);
		assertThat(derniere().getAvant()).isEqualTo("PPE");
		assertThat(derniere().getApres()).isEqualTo("NORMAL");
		routes.choisir(new Choix("29559120", ResultatControleTest.NORMAL));
		verify(base, org.mockito.Mockito.times(2)).deleteById(CLIENTE);

		assertThat(routes.choisir(null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.choisir(new Choix("29559120", null)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("Preprod et prod : toujours « normal », même avec un choix en base")
	void jamaisEnProd() {
		ScenariosControle service = scenarios(false);
		when(base.findById(any())).thenReturn(
				Optional.of(new ScenarioControle(CLIENTE, ResultatControleTest.GEL, LE.toOffsetDateTime())));

		assertThat(service.lire(CLIENTE)).isEmpty();
		service.consommer(CLIENTE);
		verify(base, never()).deleteById(eq(CLIENTE));
	}

}
