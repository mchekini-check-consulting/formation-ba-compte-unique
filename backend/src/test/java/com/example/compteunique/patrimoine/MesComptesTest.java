package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Iban;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.livreta.MonLivretAService;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.VersementEnCours;
import com.example.compteunique.patrimoine.MesComptes.Carte;
import com.example.compteunique.patrimoine.MesComptes.Vue;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.suivi.SuiviEpargne;
import com.example.compteunique.suivi.SuiviEpargne.Valorisation;

// CU-709 : une carte par compte et par contrat ; une source illisible ne touche que sa carte.
class MesComptesTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final OffsetDateTime LE = OffsetDateTime.parse("2026-12-03T00:30:00+01:00");
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 18);
	private static final LigneContrat AV1 = contrat("AV-0001", CatalogueService.Produit.AV);
	private static final LigneContrat AV2 = contrat("AV-0002", CatalogueService.Produit.AV);
	private static final LigneContrat PER = contrat("PER-0001", CatalogueService.Produit.PER);

	private final CompteService comptes = mock(CompteService.class);
	private final MonLivretAService livret = mock(MonLivretAService.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final SuiviEpargne suivi = mock(SuiviEpargne.class);
	private final OrdresService ordres = mock(OrdresService.class);
	private final PannesPatrimoine pannes = new PannesPatrimoine(comptes, mock(JournalRecette.class), true);
	private final MesComptes mesComptes = new MesComptes(comptes, livret, gestion, suivi, ordres, pannes);

	private static LigneContrat contrat(String numero, CatalogueService.Produit produit) {
		return new LigneContrat(produit, numero, LE, ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE);
	}

	private static Compte compte(long centimes) {
		Compte c = new Compte(1L, CLIENTE, Iban.de("99000000001"), 7L, LE);
		ReflectionTestUtils.setField(c, "soldeCentimes", centimes);
		ReflectionTestUtils.setField(c, "id", 42L);
		return c;
	}

	private void valeur(LigneContrat c, String montant) {
		when(suivi.valorisation(c)).thenReturn(
				new Valorisation(c.numeroContrat(), c.produit(), LE, new BigDecimal(montant), JOUR));
	}

	@BeforeEach
	void tousLesProduits() {
		when(comptes.mesComptes(JETON)).thenReturn(List.of(compte(124_050)));
		when(livret.lire(JETON)).thenReturn(Optional.of(
				new MonLivretA("LA-0001", 400_000, LE, LE, 2.4, JOUR, 0, JOUR, 2_295_000, 0, false)));
		when(gestion.contratsDe(CLIENTE)).thenReturn(List.of(AV1, AV2, PER));
		valeur(AV1, "250.00");
		valeur(AV2, "700.00");
		valeur(PER, "2000.00");
		when(ordres.versementsEnCours(any())).thenReturn(List.of());
	}

	private Carte carte(String id) {
		return mesComptes.lire(JETON).cartes().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("Règles 1 et 2 : une carte par produit, deux assurances vie comprises, avec numéro, montant et date")
	void uneCarteParProduit() {
		Vue vue = mesComptes.lire(JETON);

		assertThat(vue.cartes()).extracting(Carte::type, Carte::reference, Carte::montant).containsExactly(
				tuple(TypeProduit.COMPTE_COURANT, compte(0).getIbanMasque(), new BigDecimal("1240.50")),
				tuple(TypeProduit.LIVRET_A, "LA-0001", new BigDecimal("4000.00")),
				tuple(TypeProduit.AV, "AV-0001", new BigDecimal("250.00")),
				tuple(TypeProduit.AV, "AV-0002", new BigDecimal("700.00")),
				tuple(TypeProduit.PER, "PER-0001", new BigDecimal("2000.00")));
		assertThat(vue.cartes().subList(0, 2)).allSatisfy(c -> assertThat(c.misAJourLe()).isEqualTo(LE));
		assertThat(vue.cartes().subList(2, 5)).allSatisfy(c -> {
			assertThat(c.dateValeur()).isEqualTo(JOUR);
			assertThat(c.ouvertLe()).as("heure de Paris").isEqualTo(LocalDate.of(2026, 12, 3));
			assertThat(c.enCoursInvestissement()).isNull();
		});
		assertThat(vue.livretAIndisponible()).isFalse();
		assertThat(vue.contratsIndisponibles()).isFalse();
	}

	@Test
	@DisplayName("Règle 3 : argent en cours d'investissement à part, valeur du contrat inchangée")
	void argentEnCours() {
		when(ordres.versementsEnCours("AV-0002")).thenReturn(
				List.of(new VersementEnCours(UUID.randomUUID(), "FR0000000001", new BigDecimal("100"), LE, JOUR)));

		assertThat(carte("AV-0002").montant()).isEqualByComparingTo("700");
		assertThat(carte("AV-0002").enCoursInvestissement()).isEqualByComparingTo("100");
	}

	@Test
	@DisplayName("Nouvelle cliente : seulement son compte courant, à 0 €")
	void compteSeul() {
		when(comptes.mesComptes(JETON)).thenReturn(List.of(compte(0)));
		when(livret.lire(JETON)).thenReturn(Optional.empty());
		when(gestion.contratsDe(CLIENTE)).thenReturn(List.of());

		Vue vue = mesComptes.lire(JETON);

		assertThat(vue.cartes()).singleElement().satisfies(c -> assertThat(c.montant()).isEqualByComparingTo("0"));
		assertThat(vue.livretAIndisponible()).isFalse();
		assertThat(vue.contratsIndisponibles()).isFalse();
	}

	@Test
	@DisplayName("Précision 3 : sans compte courant, ni Livret A ni contrat lu, aucune indisponibilité")
	void sansCompte() {
		when(comptes.mesComptes(JETON)).thenReturn(List.of());

		assertThat(mesComptes.lire(JETON)).isEqualTo(new Vue(List.of(), false, false));
		verifyNoInteractions(livret, gestion, suivi, ordres);
	}

	@Test
	@DisplayName("Compte clôturé : statut et 0 €, sans date")
	void compteCloture() {
		Compte clos = compte(0);
		ReflectionTestUtils.setField(clos, "statut", Compte.CLOTURE);
		when(comptes.mesComptes(JETON)).thenReturn(List.of(clos));

		assertThat(carte("42")).satisfies(c -> {
			assertThat(c.statut()).isEqualTo("CLOTURE");
			assertThat(c.montant()).isEqualByComparingTo("0");
			assertThat(c.misAJourLe()).isNull();
		});
	}

	@Test
	@DisplayName("Règle 6 : un seul PER illisible (valeur ou argent en cours) : sa carte sans montant, les autres intactes")
	void unSeulContratIllisible() {
		when(suivi.valorisation(PER)).thenThrow(new IllegalStateException("panne"));
		when(ordres.versementsEnCours("AV-0002")).thenThrow(new IllegalStateException("panne"));

		Vue vue = mesComptes.lire(JETON);

		assertThat(vue.cartes()).hasSize(5).filteredOn(c -> c.montant() == null).extracting(Carte::reference)
				.containsExactly("AV-0002", "PER-0001");
		assertThat(carte("PER-0001")).satisfies(c -> {
			assertThat(c.dateValeur()).isNull();
			assertThat(c.ouvertLe()).isNotNull();
		});
		assertThat(vue.contratsIndisponibles()).isFalse();
	}

	@Test
	@DisplayName("Solde du compte, Livret A ou liste des contrats illisible : le reste s'affiche")
	void autresSourcesIllisibles() {
		when(comptes.mesComptes(JETON)).thenReturn(List.of(compte(-100)));
		when(livret.lire(JETON)).thenThrow(new IllegalStateException("panne"));

		Vue vue = mesComptes.lire(JETON);
		assertThat(vue.livretAIndisponible()).isTrue();
		assertThat(vue.cartes()).hasSize(4);
		assertThat(vue.cartes().get(0)).satisfies(c -> {
			assertThat(c.montant()).isNull();
			assertThat(c.misAJourLe()).isNull();
			assertThat(c.reference()).isNotBlank();
		});

		when(gestion.contratsDe(CLIENTE)).thenThrow(new IllegalStateException("panne"));
		assertThat(mesComptes.lire(JETON)).satisfies(v -> {
			assertThat(v.contratsIndisponibles()).isTrue();
			assertThat(v.cartes()).hasSize(1);
		});
	}

	@Test
	@DisplayName("Précision 4 : les pannes de recette s'appliquent, par source et par contrat")
	void pannesSimulees() {
		pannes.choisir(CLIENTE, Categorie.PLACEMENTS, true);
		assertThat(mesComptes.lire(JETON).cartes()).hasSize(5).filteredOn(c -> c.montant() == null)
				.extracting(Carte::reference).containsExactly("AV-0001", "AV-0002", "PER-0001");
		pannes.choisir(CLIENTE, Categorie.PLACEMENTS, false);

		pannes.choisir(CLIENTE, Categorie.COMPTE_COURANT, true);
		pannes.choisir(CLIENTE, Categorie.EPARGNE, true);
		assertThat(mesComptes.lire(JETON)).satisfies(v -> {
			assertThat(v.livretAIndisponible()).isTrue();
			assertThat(v.cartes().get(0).montant()).isNull();
		});
		pannes.choisir(CLIENTE, Categorie.COMPTE_COURANT, false);
		pannes.choisir(CLIENTE, Categorie.EPARGNE, false);

		pannes.choisirContrat(CLIENTE, "PER-0001", true);
		assertThat(mesComptes.lire(JETON).cartes()).filteredOn(c -> c.montant() == null).extracting(Carte::reference)
				.containsExactly("PER-0001");
	}

	@Test
	@DisplayName("Sans session, ou session fermée pendant la lecture : 401, jamais « indisponible »")
	void sansSession() {
		when(livret.lire(JETON)).thenThrow(new ClienteNonConnecteeException());
		assertThatThrownBy(() -> mesComptes.lire(JETON)).isInstanceOf(ClienteNonConnecteeException.class);
		when(comptes.mesComptes(null)).thenThrow(new ClienteNonConnecteeException());
		MesComptesController controleur = new MesComptesController(mesComptes);
		assertThatThrownBy(() -> controleur.lire(null)).isInstanceOf(ClienteNonConnecteeException.class);
		assertThat(controleur.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

}
