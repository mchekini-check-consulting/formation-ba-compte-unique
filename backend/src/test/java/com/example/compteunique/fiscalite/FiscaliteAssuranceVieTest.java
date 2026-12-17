package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.Valeurs;
import com.example.compteunique.recette.JournalRecette;

// CU-549 (AV-19) : impôt et prélèvements sociaux d'un rachat total, exemples de la story ; paramètre daté.
class FiscaliteAssuranceVieTest {

	static final Valeurs LOI_2018 = new Valeurs(LocalDate.of(2018, 1, 1), new BigDecimal("12.80"),
			new BigDecimal("7.50"), new BigDecimal("4600"), new BigDecimal("9200"), new BigDecimal("150000"),
			new BigDecimal("17.20"), 8);

	private final ParametreFiscalAvRepository versions = mock(ParametreFiscalAvRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final FiscaliteAssuranceVie fiscalite = new FiscaliteAssuranceVie(versions, dateMetier, journal);

	@BeforeEach
	void contexte() {
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 17));
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 17, 10, 0, 0, 0, DateMetier.PARIS));
	}

	@Test
	@DisplayName("Scénario 1 : après 8 ans, personne seule, 10 000 € de gains → impôt 405 €, prélèvements sociaux 1 720 €")
	void apresHuitAns() {
		assertThat(LOI_2018.impot(10_000, 50_000, 8, false)).isCloseTo(405, within(1e-9));
		assertThat(LOI_2018.prelevementsSociaux(10_000)).isCloseTo(1_720, within(1e-9));
	}

	@Test
	@DisplayName("Scénario 2 : 6 ans, 2 000 € de gains → impôt 256 €, prélèvements sociaux 344 €")
	void avantHuitAns() {
		assertThat(LOI_2018.impot(2_000, 20_000, 6, false)).isCloseTo(256, within(1e-9));
		assertThat(LOI_2018.prelevementsSociaux(2_000)).isCloseTo(344, within(1e-9));
	}

	@Test
	@DisplayName("Scénario 3 : couple, 10 000 € de gains après 8 ans → impôt 60 € (7,5 % de 800 €)")
	void couple() {
		assertThat(LOI_2018.impot(10_000, 50_000, 8, true)).isCloseTo(60, within(1e-9));
		assertThat(LOI_2018.abattement(true)).isEqualByComparingTo("9200");
	}

	@Test
	@DisplayName("Seuil de 150 000 € : 7,5 % sur la part des gains liée aux versements jusqu'au seuil, 12,8 % au-delà")
	void seuilDeVersements() {
		// 300 000 € versés : la moitié des 100 000 € de gains à 7,5 % après abattement, l'autre moitié à 12,8 %.
		assertThat(LOI_2018.impot(100_000, 300_000, 10, false)).isCloseTo(45_400 * 0.075 + 50_000 * 0.128, within(1e-6));
		// 1 500 000 € versés : 3 000 € à 7,5 %, couverts par l'abattement ; les 1 600 € restants réduisent la part à 12,8 %.
		assertThat(LOI_2018.impot(30_000, 1_500_000, 8, false)).isCloseTo(25_400 * 0.128, within(1e-6));
		// Exactement 150 000 € versés : tout au taux réduit.
		assertThat(LOI_2018.impot(10_000, 150_000, 8, false)).isCloseTo(405, within(1e-9));
	}

	@Test
	@DisplayName("Sans gain : ni impôt ni prélèvements sociaux")
	void sansGain() {
		assertThat(LOI_2018.impot(-500, 10_000, 3, false)).isZero();
		assertThat(LOI_2018.impot(0, 10_000, 9, false)).isZero();
		assertThat(LOI_2018.prelevementsSociaux(-500)).isZero();
		assertThat(LOI_2018.impot(1_000, 0, 9, false)).isZero();
	}

	@Test
	@DisplayName("Version en vigueur : la plus récente déjà commencée ; avant la première, la première")
	void enVigueur() {
		Valeurs future = new Valeurs(LocalDate.of(2027, 1, 1), new BigDecimal("15"), LOI_2018.tauxReduitPct(),
				LOI_2018.abattementSeul(), LOI_2018.abattementCouple(), LOI_2018.seuilVersements(),
				LOI_2018.tauxPrelevementsSociauxPct(), 8);
		when(versions.findAllByOrderByDebutValiditeDesc())
				.thenReturn(List.of(new ParametreFiscalAv(future, null), new ParametreFiscalAv(LOI_2018, null)));

		assertThat(fiscalite.enVigueur()).isEqualTo(LOI_2018);
		assertThat(fiscalite.versions()).containsExactly(future, LOI_2018);

		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2010, 1, 1));
		assertThat(fiscalite.enVigueur()).isEqualTo(LOI_2018);
	}

	@Test
	@DisplayName("Aucune version : erreur de configuration")
	void aucuneVersion() {
		when(versions.findAllByOrderByDebutValiditeDesc()).thenReturn(List.of());

		assertThatThrownBy(fiscalite::enVigueur).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("Ajout d'une version datée, notée dans le journal de recette ; jamais de remplacement")
	void ajouter() {
		Valeurs loi2027 = new Valeurs(LocalDate.of(2027, 1, 1), new BigDecimal("12.8"), new BigDecimal("7.5"),
				new BigDecimal("4600"), new BigDecimal("9200"), new BigDecimal("150000"), new BigDecimal("18.6"), 8);
		when(versions.saveAndFlush(any())).thenAnswer(appel -> appel.getArgument(0));

		assertThat(fiscalite.ajouter(loi2027)).isEqualTo(loi2027);
		verify(journal).enregistrer(eq(FiscaliteAssuranceVie.PAGE), eq("Fiscalité de l'assurance vie"), eq("—"),
				eq("version du 2027-01-01"));

		when(versions.existsByDebutValidite(loi2027.debutValidite())).thenReturn(true);
		assertThatThrownBy(() -> fiscalite.ajouter(loi2027)).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.CONFLICT));
	}

	@Test
	@DisplayName("Ajout refusé (400) : date absente, taux hors 0-100 %, montant négatif, seuil nul, ancienneté hors 1-50 ans")
	void ajoutRefuse() {
		BigDecimal t = LOI_2018.tauxForfaitairePct();
		BigDecimal m = LOI_2018.abattementSeul();
		List<Valeurs> invalides = List.of(
				new Valeurs(null, t, t, m, m, m, t, 8),
				new Valeurs(LOI_2018.debutValidite(), new BigDecimal("101"), t, m, m, m, t, 8),
				new Valeurs(LOI_2018.debutValidite(), t, new BigDecimal("7.555"), m, m, m, t, 8),
				new Valeurs(LOI_2018.debutValidite(), t, t, new BigDecimal("-1"), m, m, t, 8),
				new Valeurs(LOI_2018.debutValidite(), t, t, m, m, BigDecimal.ZERO, t, 8),
				new Valeurs(LOI_2018.debutValidite(), t, t, m, m, m, null, 8),
				new Valeurs(LOI_2018.debutValidite(), t, t, m, m, m, t, 0),
				new Valeurs(LOI_2018.debutValidite(), t, t, m, m, m, t, 51));

		assertThatThrownBy(() -> fiscalite.ajouter(null)).isInstanceOf(DemandeRefusee.class);
		invalides.forEach(v -> assertThatThrownBy(() -> fiscalite.ajouter(v)).as(v.toString())
				.isInstanceOfSatisfying(DemandeRefusee.class,
						r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST)));
		verify(versions, never()).saveAndFlush(any());
	}

}
