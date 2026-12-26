package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.patrimoine.PannesPatrimoine.SourceIndisponible;
import com.example.compteunique.patrimoine.PannesPatrimoineController.Choix;
import com.example.compteunique.patrimoine.PannesPatrimoineController.ChoixContrat;
import com.example.compteunique.patrimoine.PannesPatrimoineController.Contrat;
import com.example.compteunique.patrimoine.PannesPatrimoineController.Etat;
import com.example.compteunique.recette.JournalRecette;

// CU-354 (outil de recette) : source de Mon patrimoine en panne pour une cliente, jusqu'à son annulation.
class PannesPatrimoineTest {

	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final UUID AUTRE = UUID.fromString("00000000-0000-0000-0000-000000000002");

	private final CompteService comptes = mock(CompteService.class);
	private final JournalRecette journal = mock(JournalRecette.class);

	@Test
	@DisplayName("En panne pour une cliente et une source seulement, jusqu'à son annulation ; journal à chaque changement")
	void panneParClienteEtSource() {
		when(comptes.identifiantMasque(CLIENTE)).thenReturn("•••••001");
		PannesPatrimoine pannes = new PannesPatrimoine(comptes, journal, true);

		pannes.choisir(CLIENTE, Categorie.PLACEMENTS, true);
		pannes.choisir(CLIENTE, Categorie.PLACEMENTS, true);

		assertThatThrownBy(() -> pannes.verifier(CLIENTE, Categorie.PLACEMENTS)).isInstanceOf(SourceIndisponible.class);
		assertThatThrownBy(() -> pannes.verifier(CLIENTE, Categorie.PLACEMENTS)).isInstanceOf(SourceIndisponible.class);
		assertThatCode(() -> pannes.verifier(CLIENTE, Categorie.EPARGNE)).doesNotThrowAnyException();
		assertThatCode(() -> pannes.verifier(AUTRE, Categorie.PLACEMENTS)).doesNotThrowAnyException();
		verify(journal).enregistrer(PannesPatrimoine.PAGE,
				"Source « PLACEMENTS » de Mon patrimoine de la cliente •••••001", "disponible", "indisponible");

		pannes.choisir(CLIENTE, Categorie.PLACEMENTS, false);

		assertThat(pannes.sources(CLIENTE)).isEmpty();
		verify(journal, times(2)).enregistrer(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	@DisplayName("Hors local, dev et qualif (PANNES_SIMULEES à false) : rien n'est jamais en panne")
	void inactive() {
		PannesPatrimoine pannes = new PannesPatrimoine(comptes, journal, false);

		pannes.choisir(CLIENTE, Categorie.COMPTE_COURANT, true);

		assertThat(pannes.sources(CLIENTE)).isEmpty();
		assertThatCode(() -> pannes.verifier(CLIENTE, Categorie.COMPTE_COURANT)).doesNotThrowAnyException();
		verify(journal, never()).enregistrer(anyString(), anyString(), anyString(), anyString());
	}

	@Test
	@DisplayName("CU-709 : un contrat en panne, seulement parmi ceux de la cliente choisie et si les pannes sont activées")
	void panneDUnContrat() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteParIdentifiant("12345678")).thenReturn(compte);
		ModeDeGestion gestion = mock(ModeDeGestion.class);
		when(gestion.contratsDe(CLIENTE)).thenReturn(List.of(new LigneContrat(Produit.PER, "PER-1",
				OffsetDateTime.parse("2026-12-01T10:00:00Z"), ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE)));
		PannesPatrimoine pannes = new PannesPatrimoine(comptes, journal, true);
		PannesPatrimoineController controleur = new PannesPatrimoineController(pannes, comptes, gestion);

		assertThat(controleur.lire("12345678").contrats()).containsExactly(new Contrat(Produit.PER, "PER-1", false));
		controleur.choisirContrat(new ChoixContrat("12345678", "PER-1", true));
		assertThat(controleur.lire("12345678").contrats()).containsExactly(new Contrat(Produit.PER, "PER-1", true));
		assertThatThrownBy(() -> pannes.verifierContrat(CLIENTE, "PER-1")).isInstanceOf(SourceIndisponible.class);
		assertThatCode(() -> pannes.verifierContrat(AUTRE, "PER-1")).doesNotThrowAnyException();
		controleur.choisirContrat(new ChoixContrat("12345678", "PER-1", false));
		assertThat(pannes.contrats(CLIENTE)).isEmpty();

		assertThat(controleur.choisirContrat(new ChoixContrat("12345678", "PER-AUTRE", true)).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(controleur.choisirContrat(new ChoixContrat("12345678", null, true)).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(controleur.choisirContrat(null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		PannesPatrimoine inactives = new PannesPatrimoine(comptes, journal, false);
		inactives.choisirContrat(CLIENTE, "PER-1", true);
		assertThat(inactives.contrats(CLIENTE)).isEmpty();
	}

	@Test
	@DisplayName("Page de test : lecture, choix, demande incomplète refusée, cliente inconnue en 404")
	void controleur() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteParIdentifiant("12345678")).thenReturn(compte);
		PannesPatrimoineController controleur = new PannesPatrimoineController(
				new PannesPatrimoine(comptes, journal, true), comptes, mock(ModeDeGestion.class));

		assertThat(controleur.lire("12345678").sources()).isEmpty();
		assertThat(controleur.choisir(new Choix("12345678", Categorie.CREDITS, true)).getBody())
				.isEqualTo(new Etat(java.util.EnumSet.of(Categorie.CREDITS), List.of()));
		assertThat(controleur.choisir(new Choix("12345678", null, true)).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(controleur.choisir(null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(controleur.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		when(comptes.compteParIdentifiant("00000000")).thenThrow(new CompteInaccessibleException());
		assertThatThrownBy(() -> controleur.lire("00000000")).isInstanceOf(CompteInaccessibleException.class);
	}

}
