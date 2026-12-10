package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.recette.PanneVersement.PanneSimulee;
import com.example.compteunique.recette.PanneVersementController.Choix;
import com.example.compteunique.recette.PanneVersementController.Etat;

class PanneVersementTest {

	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final UUID AUTRE = UUID.fromString("00000000-0000-0000-0000-000000000002");

	private final CompteService comptes = mock(CompteService.class);
	private final JournalRecette journal = mock(JournalRecette.class);

	@Test
	@DisplayName("Armée pour une cliente : une seule panne, pour elle seulement, puis désarmée")
	void uneSeulePanneParCliente() {
		when(comptes.identifiantMasque(CLIENTE)).thenReturn("•••••001");
		PanneVersement pannes = new PanneVersement(comptes, journal, true);

		pannes.choisir(CLIENTE, true);

		assertThatCode(() -> pannes.declencherSiArmee(AUTRE)).doesNotThrowAnyException();
		assertThatThrownBy(() -> pannes.declencherSiArmee(CLIENTE)).isInstanceOfSatisfying(PanneSimulee.class,
				panne -> assertThat(panne.technique() && panne.simulee()).isTrue());
		assertThatCode(() -> pannes.declencherSiArmee(CLIENTE)).doesNotThrowAnyException();
		assertThat(pannes.armee(CLIENTE)).isFalse();
		verify(journal).enregistrer(PanneVersement.PAGE,
				"Panne du prochain versement libre de la cliente •••••001", "aucune", "armée");
	}

	@Test
	@DisplayName("Armer deux fois n'écrit qu'une ligne au journal de recette ; annuler en écrit une autre")
	void journalSeulementAuChangement() {
		PanneVersement pannes = new PanneVersement(comptes, journal, true);

		pannes.choisir(CLIENTE, true);
		pannes.choisir(CLIENTE, true);
		pannes.choisir(CLIENTE, false);

		verify(journal, times(2)).enregistrer(anyString(), anyString(), anyString(), anyString());
		assertThat(pannes.armee(CLIENTE)).isFalse();
	}

	@Test
	@DisplayName("Page de test : lire, armer, annuler ; choix incomplet refusé ; cliente inconnue → 404")
	void routesDeLaPageDeTest() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteParIdentifiant("00000001")).thenReturn(compte);
		PanneVersementController routes = new PanneVersementController(new PanneVersement(comptes, journal, true),
				comptes);

		assertThat(routes.lire("00000001").armee()).isFalse();
		assertThat(routes.choisir(new Choix("00000001", true)).getBody()).isEqualTo(new Etat(true));
		assertThat(routes.lire("00000001").armee()).isTrue();
		assertThat(routes.choisir(new Choix("00000001", false)).getBody()).isEqualTo(new Etat(false));
		assertThat(routes.choisir(new Choix("00000001", null)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.choisir(null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(routes.inconnue().getBody().message()).isEqualTo(CompteService.CLIENTE_INCONNUE);
	}

	@Test
	@DisplayName("Preprod et prod (PANNES_SIMULEES=false) : rien n'est jamais armé ni déclenché")
	void inactiveHorsTest() {
		PanneVersement pannes = new PanneVersement(comptes, journal, false);

		pannes.choisir(CLIENTE, true);

		assertThat(pannes.armee(CLIENTE)).isFalse();
		assertThatCode(() -> pannes.declencherSiArmee(CLIENTE)).doesNotThrowAnyException();
		verify(journal, never()).enregistrer(anyString(), anyString(), anyString(), anyString());
	}

}
