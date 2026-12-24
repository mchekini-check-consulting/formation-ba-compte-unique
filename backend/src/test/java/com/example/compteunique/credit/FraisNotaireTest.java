package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.example.compteunique.credit.FraisNotaire.Achat;
import com.example.compteunique.credit.FraisNotaire.Estimation;
import com.example.compteunique.credit.SimulateurImmobilier.TypeBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.datemetier.DateMetier;

// CU-590 : exemples du PO (24/12/2026). Les taux de la base sont contrôlés dans SimulateurImmobilierIT.
class FraisNotaireTest {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);
	private static final LocalDate JUIN = LocalDate.of(2026, 6, 1);

	private final Baremes baremes = mock(Baremes.class);
	private final TauxDepartementRepository taux = mock(TauxDepartementRepository.class);
	private final TarifOutreMerRepository outreMer = mock(TarifOutreMerRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final FraisNotaire frais = new FraisNotaire(baremes, taux, outreMer, dateMetier);

	static Map<TypeBareme, BigDecimal> valeurs() {
		Map<TypeBareme, BigDecimal> v = new EnumMap<>(TypeBareme.class);
		v.put(TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_1, d("3.870"));
		v.put(TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_2, d("1.596"));
		v.put(TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_3, d("1.064"));
		v.put(TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_4, d("0.799"));
		v.put(TypeBareme.NOTAIRE_TVA, d("20"));
		v.put(TypeBareme.NOTAIRE_CONTRIBUTION, d("0.10"));
		v.put(TypeBareme.NOTAIRE_AUTRES_FRAIS, d("1200"));
		v.put(TypeBareme.NOTAIRE_FRAIS_ASSIETTE, d("2.37"));
		v.put(TypeBareme.NOTAIRE_TAXE_COMMUNALE, d("1.20"));
		v.put(TypeBareme.NOTAIRE_PLAFOND_PREMIER_ACHAT, d("4.50"));
		v.put(TypeBareme.NOTAIRE_TAXES_NEUF, d("0.715"));
		return v;
	}

	private static BigDecimal d(String valeur) {
		return new BigDecimal(valeur);
	}

	@BeforeEach
	void contexte() {
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(baremes.trouver(any(), eq("Frais de notaire non estimés"))).thenReturn(Optional.of(valeurs()));
	}

	private void taux(String departement, String pct, LocalDate fin) {
		when(taux.findFirstByDepartementAndDateDebutLessThanEqualOrderByDateDebutDesc(eq(departement), any()))
				.thenReturn(Optional.of(new TauxDepartement(departement, d(pct), JUIN, fin, "Test")));
	}

	private static Achat ancien(String prix, String departement, Boolean proprietaire) {
		return new Achat(TypeBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE, d(prix), departement, proprietaire);
	}

	@Test
	@DisplayName("Ancien de 250 000 €, département à 5 % : 20 119,95 €, détail de chaque poste, taux exact de 6,3185 %")
	void detail() {
		taux("33", "5.00", null);
		Estimation e = frais.estimer(ancien("250000", "33", null)).orElseThrow();

		assertThat(e.taxes()).isEqualByComparingTo("15796.25");
		assertThat(e.honoraires()).isEqualByComparingTo("2873.70");
		assertThat(e.contribution()).isEqualByComparingTo("250.00");
		assertThat(e.autres()).isEqualByComparingTo("1200.00");
		assertThat(e.total()).isEqualByComparingTo("20119.95");
		assertThat(e.tauxTaxesPct()).isEqualByComparingTo("6.3185");
		assertThat(e.outreMer()).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "33, 5.00, 250000, true, 20119.95, 6.3185", "33, 5.00, 250000, , 20119.95, 6.3185",
			"33, 5.00, 250000, false, 18840.33, 5.80665", "06, 4.50, 250000, true, 18840.33, 5.80665",
			"06, 4.50, 250000, false, 18840.33, 5.80665", "36, 3.80, 250000, true, 17048.85, 5.09006",
			"36, 3.80, 250000, false, 17048.85, 5.09006", "33, 5.00, 180000, , 14955.84, 6.3185" })
	@DisplayName("Ancien : taux du département et premier achat (propriétaire = non)")
	void ancien(String departement, String tauxVote, String prix, Boolean proprietaire, String total, String tauxTaxes) {
		taux(departement, tauxVote, null);
		Estimation e = frais.estimer(ancien(prix, departement, proprietaire)).orElseThrow();

		assertThat(e.total()).isEqualByComparingTo(total);
		assertThat(e.tauxTaxesPct()).isEqualByComparingTo(tauxTaxes);
	}

	@ParameterizedTest
	@CsvSource({ "RESIDENCE_SECONDAIRE", "LOCATION" })
	@DisplayName("Premier achat : seulement pour une résidence principale")
	void premierAchatResidencePrincipaleSeulement(UsageBien usage) {
		taux("33", "5.00", null);
		assertThat(frais.estimer(new Achat(TypeBien.ANCIEN, usage, d("250000"), "33", false)).orElseThrow().total())
				.isEqualByComparingTo("20119.95");
	}

	@Test
	@DisplayName("Neuf de 250 000 € : 6 111,20 €, sans département ; construction : jamais estimée")
	void neufEtConstruction() {
		Estimation neuf = frais.estimer(new Achat(TypeBien.NEUF, UsageBien.LOCATION, d("250000"), null, null)).orElseThrow();
		assertThat(neuf.total()).isEqualByComparingTo("6111.20");
		assertThat(neuf.tauxTaxesPct()).isEqualByComparingTo("0.715");
		verifyNoInteractions(taux, outreMer);

		assertThat(frais.estimer(new Achat(TypeBien.CONSTRUCTION, UsageBien.LOCATION, d("250000"), "33", null))).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "971, 4.50, 23, 8.5, 3195.91, 19162.54", "972, 5.00, 24, 8.5, 3221.90, 20468.15",
			"973, 5.00, 20, 0, 2873.70, 20119.95", "974, 5.00, 36, 8.5, 3533.69, 20779.94",
			"976, 4.50, 36, 0, 3256.86, 19223.49" })
	@DisplayName("Outre-mer : honoraires majorés et TVA du département, contribution de 0,10 %")
	void outreMer(String departement, String tauxVote, String majoration, String tva, String honoraires, String total) {
		taux(departement, tauxVote, null);
		when(outreMer.findFirstByDepartementAndDateDebutLessThanEqualOrderByDateDebutDesc(departement, JOUR))
				.thenReturn(Optional.of(new TarifOutreMer(departement, d(majoration), d(tva), d("0.10"), JUIN, null, "Test")));
		Estimation e = frais.estimer(ancien("250000", departement, null)).orElseThrow();

		assertThat(e.honoraires()).isEqualByComparingTo(honoraires);
		assertThat(e.total()).isEqualByComparingTo(total);
		assertThat(e.outreMer()).isTrue();
	}

	@Test
	@DisplayName("Hautes-Alpes : 18 840,33 € le 31/12/2026, aucune estimation le 01/01/2027, équipe alertée")
	void tauxPerime() {
		taux("05", "4.50", LocalDate.of(2026, 12, 31));
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 31));
		assertThat(frais.estimer(ancien("250000", "05", null)).orElseThrow().total()).isEqualByComparingTo("18840.33");
		verify(baremes, never()).alerterUneFois(anyString());

		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2027, 1, 1));
		assertThat(frais.estimer(ancien("250000", "05", null))).isEmpty();
		verify(baremes).alerterUneFois(
				"Frais de notaire non estimés, taux du département 05 absent ou périmé (fin le 31/12/2026)");
	}

	@Test
	@DisplayName("Taux absent, tarif d'outre-mer absent ou honoraires absents : aucune estimation")
	void valeurAbsente() {
		assertThat(frais.estimer(ancien("250000", "33", null))).isEmpty();
		verify(baremes).alerterUneFois("Frais de notaire non estimés, taux du département 33 absent ou périmé");

		taux("974", "5.00", null);
		assertThat(frais.estimer(ancien("250000", "974", null))).isEmpty();
		verify(baremes).alerterUneFois(
				"Frais de notaire non estimés, tarif d'outre-mer du département 974 absent ou périmé");

		when(baremes.trouver(any(), any())).thenReturn(Optional.empty());
		assertThat(frais.estimer(new Achat(TypeBien.NEUF, null, d("250000"), null, null))).isEmpty();
	}

	@Test
	@DisplayName("101 départements, chacun une fois ; outre-mer reconnu")
	void departements() {
		assertThat(Departements.TOUS).hasSize(101).extracting(Departements.Departement::code).doesNotHaveDuplicates()
				.contains("2A", "2B", "976").doesNotContain("20", "975");
		assertThat(Departements.outreMer("971")).isTrue();
		assertThat(Departements.outreMer("2A")).isFalse();
	}

}
