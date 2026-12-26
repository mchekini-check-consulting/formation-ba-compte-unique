package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Iban;
import com.example.compteunique.credit.CreditsCliente;
import com.example.compteunique.credit.CreditsCliente.Credit;
import com.example.compteunique.credit.CreditsCliente.StatutCredit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.livreta.MonLivretAService;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.VersementEnCours;
import com.example.compteunique.patrimoine.Patrimoine.PatrimoineInactif;
import com.example.compteunique.patrimoine.Patrimoine.Vue;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.suivi.SuiviEpargne;
import com.example.compteunique.suivi.SuiviEpargne.Valorisation;

// CU-356 (liste des produits) et CU-358 (totaux) : chaque rubrique reprend le montant de la source de la page de son
// produit, sans le recalculer ; une source en erreur ne fait pas échouer la page.
class PatrimoineTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 18);
	private static final OffsetDateTime HIER = OffsetDateTime.of(2026, 12, 17, 9, 0, 0, 0, ZoneOffset.UTC);

	private final CompteService comptes = mock(CompteService.class);
	private final MonLivretAService livret = mock(MonLivretAService.class);
	private final SuiviEpargne suivi = mock(SuiviEpargne.class);
	private final OrdresService ordres = mock(OrdresService.class);
	private final CreditsCliente credits = mock(CreditsCliente.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final PannesPatrimoine pannes = new PannesPatrimoine(comptes, mock(JournalRecette.class), true);
	private final Patrimoine patrimoine = new Patrimoine(comptes, livret, suivi, ordres, credits, pannes,
			fonctionnalites, dateMetier);

	private static Compte compte(long centimes) {
		Compte c = new Compte(1L, CLIENTE, Iban.de("99000000001"), 7L, HIER);
		if (centimes > 0) {
			c.crediter(centimes, HIER);
		}
		ReflectionTestUtils.setField(c, "id", 42L);
		return c;
	}

	private static MonLivretA livretA(long centimes) {
		return new MonLivretA("LA-0001", centimes, HIER, HIER, 2.4, AUJOURDHUI, 0, AUJOURDHUI, 2_295_000, 0, false);
	}

	@BeforeEach
	void sources() {
		when(fonctionnalites.etats()).thenReturn(Map.of(Patrimoine.INTERRUPTEUR, true));
		when(dateMetier.aujourdhui()).thenReturn(AUJOURDHUI);
		when(comptes.mesComptes(JETON)).thenReturn(List.of(compte(124_050)));
		when(livret.lire(JETON)).thenReturn(Optional.of(livretA(400_000)));
		when(suivi.valorisations(JETON)).thenReturn(List.of(
				new Valorisation("PER-0001", CatalogueService.Produit.PER, HIER, new BigDecimal("2000.00"),
						LocalDate.of(2026, 12, 16)),
				new Valorisation("AV-0001", CatalogueService.Produit.AV, HIER, new BigDecimal("1500.00"),
						LocalDate.of(2026, 12, 15))));
		when(ordres.versementsEnCours(any())).thenReturn(List.of());
		when(credits.credits(CLIENTE)).thenReturn(List.of());
	}

	private static Rubrique rubrique(Vue vue, Categorie c) {
		return vue.rubriques().stream().filter(r -> r.categorie() == c).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("CU-356 sc. 1 et 2 : chaque produit dans sa rubrique, avec le montant et la date de sa page")
	void plusieursProduits() {
		Vue vue = patrimoine.lire(JETON);

		assertThat(rubrique(vue, Categorie.COMPTE_COURANT).produits()).singleElement().satisfies(p -> {
			assertThat(p.montant()).isEqualByComparingTo("1240.50");
			assertThat(p.id()).isEqualTo("42");
			assertThat(p.reference()).isEqualTo(compte(0).getIbanMasque());
		});
		assertThat(rubrique(vue, Categorie.EPARGNE).produits()).singleElement()
				.satisfies(p -> assertThat(p.montant()).isEqualByComparingTo("4000.00"));
		assertThat(rubrique(vue, Categorie.PLACEMENTS).produits())
				.extracting(Produit::type, Produit::reference, Produit::montant, Produit::dateValeur)
				.containsExactly(
						org.assertj.core.groups.Tuple.tuple(TypeProduit.PER, "PER-0001", new BigDecimal("2000.00"),
								LocalDate.of(2026, 12, 16)),
						org.assertj.core.groups.Tuple.tuple(TypeProduit.AV, "AV-0001", new BigDecimal("1500.00"),
								LocalDate.of(2026, 12, 15)));
		assertThat(vue.totaux().avoirs()).isEqualByComparingTo("8740.50");
		assertThat(vue.totaux().dettes()).isEqualByComparingTo("0");
		assertThat(vue.repartition()).hasSize(3);
	}

	@Test
	@DisplayName("CU-356 sc. 3 : 100 € en cours d'investissement sous le PER, valeur du PER identique à /suivi")
	void versementEnCours() {
		when(ordres.versementsEnCours("PER-0001")).thenReturn(List.of(
				new VersementEnCours(UUID.randomUUID(), "FR0000000001", new BigDecimal("100"), HIER, AUJOURDHUI)));

		Vue vue = patrimoine.lire(JETON);

		Produit per = rubrique(vue, Categorie.PLACEMENTS).produits().get(0);
		assertThat(per.montant()).isEqualByComparingTo("2000.00");
		assertThat(per.enCoursInvestissement()).isEqualByComparingTo("100.00");
		assertThat(rubrique(vue, Categorie.PLACEMENTS).produits().get(1).enCoursInvestissement()).isNull();
		assertThat(vue.totaux().avoirs()).isEqualByComparingTo("8840.50");
	}

	@Test
	@DisplayName("CU-356 sc. 4 : seulement un compte courant → les autres rubriques sont vides et disponibles")
	void seulementUnCompte() {
		when(livret.lire(JETON)).thenReturn(Optional.empty());
		when(suivi.valorisations(JETON)).thenReturn(List.of());

		Vue vue = patrimoine.lire(JETON);

		assertThat(vue.rubriques()).allSatisfy(r -> assertThat(r.disponible()).isTrue());
		assertThat(rubrique(vue, Categorie.EPARGNE).produits()).isEmpty();
		assertThat(rubrique(vue, Categorie.PLACEMENTS).produits()).isEmpty();
		assertThat(rubrique(vue, Categorie.CREDITS).produits()).isEmpty();
		assertThat(vue.repartition()).extracting(CalculPatrimoine.Part::pourcentage).containsExactly(100);
	}

	@Test
	@DisplayName("CU-356 sc. 5, 6 et 7 : crédit en attente (délai affiché), crédit en cours (dette), crédit rétracté (absent)")
	void credits() {
		when(credits.credits(CLIENTE)).thenReturn(List.of(
				Credit.enAttenteDesFonds("11", new BigDecimal("3000"), new BigDecimal("90.00"),
						AUJOURDHUI.minusDays(3), 14),
				new Credit("12", StatutCredit.FONDS_VERSES, new BigDecimal("5000"), AUJOURDHUI.minusMonths(6),
						AUJOURDHUI.minusMonths(6).plusDays(14), new BigDecimal("4000"), new BigDecimal("150.00"),
						AUJOURDHUI.plusDays(10)),
				new Credit("13", StatutCredit.RETRACTE, new BigDecimal("2000"), AUJOURDHUI.minusDays(5),
						AUJOURDHUI.plusDays(9), null, null, null)));

		Vue vue = patrimoine.lire(JETON);

		List<Produit> liste = rubrique(vue, Categorie.CREDITS).produits();
		assertThat(liste).extracting(Produit::id).containsExactly("11", "12");
		assertThat(liste.get(0)).satisfies(p -> {
			assertThat(p.statut()).isEqualTo("EN_ATTENTE_DES_FONDS");
			assertThat(p.montant()).isEqualByComparingTo("3000");
			assertThat(p.finRetractation()).isEqualTo(AUJOURDHUI.plusDays(11));
		});
		assertThat(liste.get(1)).satisfies(p -> {
			assertThat(p.montant()).isEqualByComparingTo("4000");
			assertThat(p.mensualite()).isEqualByComparingTo("150.00");
			assertThat(p.prochaineEcheance()).isEqualTo(AUJOURDHUI.plusDays(10));
			assertThat(p.finRetractation()).as("délai terminé : plus affiché").isNull();
		});
		assertThat(vue.totaux().dettes()).isEqualByComparingTo("4000");
		assertThat(vue.repartition()).extracting(CalculPatrimoine.Part::categorie).doesNotContain(Categorie.CREDITS);
	}

	@Test
	@DisplayName("Fin du délai de rétractation : affichée jusqu'au dernier jour compris")
	void dernierJourDuDelai() {
		Credit c = Credit.enAttenteDesFonds("11", BigDecimal.TEN, BigDecimal.ONE, AUJOURDHUI.minusDays(14), 14);

		assertThat(Patrimoine.credit(c, AUJOURDHUI).finRetractation()).isEqualTo(AUJOURDHUI);
		assertThat(Patrimoine.credit(c, AUJOURDHUI.plusDays(1)).finRetractation()).isNull();
	}

	@Test
	@DisplayName("CU-356 sc. 8 / CU-358 sc. 6 : placements illisibles → rubrique indisponible, autres affichées, sans total")
	void sourceEnErreur() {
		when(suivi.valorisations(JETON)).thenThrow(new IllegalStateException("panne"));

		Vue vue = patrimoine.lire(JETON);

		assertThat(rubrique(vue, Categorie.PLACEMENTS).disponible()).isFalse();
		assertThat(rubrique(vue, Categorie.COMPTE_COURANT).produits()).hasSize(1);
		assertThat(rubrique(vue, Categorie.EPARGNE).produits()).hasSize(1);
		assertThat(vue.totaux()).isNull();
		assertThat(vue.repartition()).isEmpty();
	}

	@Test
	@DisplayName("Solde que la page du compte refuse d'afficher (négatif) → compte courant indisponible, jamais de total faux")
	void soldeNonAffichable() {
		Compte negatif = compte(0);
		ReflectionTestUtils.setField(negatif, "soldeCentimes", -100L);
		when(comptes.mesComptes(JETON)).thenReturn(List.of(negatif));

		Vue vue = patrimoine.lire(JETON);

		assertThat(rubrique(vue, Categorie.COMPTE_COURANT).disponible()).isFalse();
		assertThat(vue.totaux()).isNull();
	}

	@Test
	@DisplayName("Outil de recette : chaque source peut être mise en panne pour la cliente")
	void pannesSimulees() {
		for (Categorie source : Categorie.values()) {
			pannes.choisir(CLIENTE, source, true);

			Vue vue = patrimoine.lire(JETON);

			assertThat(rubrique(vue, source).disponible()).as(source.name()).isFalse();
			assertThat(vue.totaux()).isNull();
			pannes.choisir(CLIENTE, source, false);
		}
		assertThat(patrimoine.lire(JETON).totaux()).isNotNull();

		// CU-709 : un seul contrat en panne rend toute la rubrique indisponible, comme une vraie erreur.
		pannes.choisirContrat(CLIENTE, "PER-0001", true);
		assertThat(rubrique(patrimoine.lire(JETON), Categorie.PLACEMENTS).disponible()).isFalse();
	}

	@Test
	@DisplayName("CU-706 : deux assurances vie : une ligne par contrat, avec sa date d'ouverture ; le total compte les deux")
	void deuxAssurancesVie() {
		OffsetDateTime ouverture = OffsetDateTime.parse("2026-12-03T00:30:00+01:00");
		when(suivi.valorisations(JETON)).thenReturn(List.of(
				new Valorisation("AV-0001", CatalogueService.Produit.AV, ouverture, new BigDecimal("1500.00"), AUJOURDHUI),
				new Valorisation("AV-0002", CatalogueService.Produit.AV, ouverture.plusDays(1), new BigDecimal("700.00"),
						AUJOURDHUI)));

		Vue vue = patrimoine.lire(JETON);

		assertThat(rubrique(vue, Categorie.PLACEMENTS).produits()).extracting(Produit::reference, Produit::ouvertLe)
				.containsExactly(org.assertj.core.groups.Tuple.tuple("AV-0001", LocalDate.of(2026, 12, 3)),
						org.assertj.core.groups.Tuple.tuple("AV-0002", LocalDate.of(2026, 12, 4)));
		// Compte 1 240,50 + Livret A 4 000 + 1 500 + 700.
		assertThat(vue.totaux().avoirs()).isEqualByComparingTo("7440.50");
	}

	@Test
	@DisplayName("Sans compte courant : aucun produit, aucune autre source lue")
	void sansCompte() {
		when(comptes.mesComptes(JETON)).thenReturn(List.of());

		Vue vue = patrimoine.lire(JETON);

		assertThat(vue.rubriques()).allSatisfy(r -> assertThat(r.produits()).isEmpty());
		assertThat(vue.totaux().net()).isEqualByComparingTo("0");
		verifyNoInteractions(livret, suivi, credits);
	}

	@Test
	@DisplayName("Sans session : refus (401), aucune source lue")
	void sansSession() {
		when(comptes.mesComptes(JETON)).thenThrow(new ClienteNonConnecteeException());

		assertThatThrownBy(() -> patrimoine.lire(JETON)).isInstanceOf(ClienteNonConnecteeException.class);
		verifyNoInteractions(livret, suivi, credits);
	}

	@Test
	@DisplayName("Session expirée pendant la lecture d'une source : refus (401), pas « indisponible »")
	void sessionExpireeEnCours() {
		when(livret.lire(JETON)).thenThrow(new ClienteNonConnecteeException());

		assertThatThrownBy(() -> patrimoine.lire(JETON)).isInstanceOf(ClienteNonConnecteeException.class);
	}

	@Test
	@DisplayName("FONCTIONNALITE_PATRIMOINE désactivé : la page n'existe pas")
	void interrupteurDesactive() {
		when(fonctionnalites.etats()).thenReturn(Map.of(Patrimoine.INTERRUPTEUR, false));

		assertThatThrownBy(() -> patrimoine.lire(JETON)).isInstanceOf(PatrimoineInactif.class);
		verifyNoInteractions(comptes);
	}

}
