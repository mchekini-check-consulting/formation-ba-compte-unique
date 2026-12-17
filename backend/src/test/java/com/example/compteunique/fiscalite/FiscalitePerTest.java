package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
import com.example.compteunique.recette.JournalRecette;

// CU-555 à CU-557 : fiscalité datée du PER (plafond, report, rente) et listes « clé=valeur ».
class FiscalitePerTest {

	static final FiscalitePer.Valeurs V2026 = new FiscalitePer.Valeurs(LocalDate.of(2026, 1, 1),
			"2023=43992;2024=46368;2025=47100;2026=48060", "2000=3;2026=5", new BigDecimal("10.00"), new BigDecimal("8"),
			70, new BigDecimal("12.80"), new BigDecimal("18.60"), new BigDecimal("10.00"), "0=70;50=50;60=40;70=30");

	private final ParametreFiscalPerRepository versions = mock(ParametreFiscalPerRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final FiscalitePer fiscalite = new FiscalitePer(versions, dateMetier, journal);

	@BeforeEach
	void contexte() {
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 17));
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 17, 10, 0, 0, 0, DateMetier.PARIS));
	}

	@Test
	@DisplayName("Paliers : valeur du palier, interpolation, bornes ; texte mal écrit → vide")
	void paliers() {
		Paliers conversion = Paliers.lire("60=3.6; 62=3.8 ;64=4.0");
		assertThat(conversion.valeur(63)).isEqualByComparingTo("3.8");
		assertThat(conversion.valeur(50)).as("avant la première clé").isEqualByComparingTo("3.6");
		assertThat(conversion.interpoler(63)).isEqualTo(3.9, within(1e-9));
		assertThat(conversion.interpoler(64)).isEqualTo(4.0, within(1e-9));
		assertThat(conversion.interpoler(80)).isEqualTo(4.0, within(1e-9));
		assertThat(conversion.interpoler(55)).isEqualTo(3.6, within(1e-9));
		assertThat(conversion.derniereCle()).isEqualTo(64);
		assertThat(conversion.enListe()).containsKeys(60, 62, 64);
		List.of("", "60", "60=x", "a=1", "60=-1", "60=1;60=2", "60=1=2").forEach(t -> assertThat(Paliers.lire(t))
				.as(t).isNull());
		assertThat(Paliers.lire(null)).isNull();
	}

	@Test
	@DisplayName("Report : 3 ans jusqu'aux plafonds 2025, 5 ans ensuite ; fractions de rente par âge ; PASS futur = dernier")
	void valeurs() {
		assertThat(V2026.dureeReport(2023)).isEqualTo(3);
		assertThat(V2026.dureeReport(2025)).isEqualTo(3);
		assertThat(V2026.dureeReport(2026)).isEqualTo(5);
		assertThat(V2026.dureeReport(2030)).isEqualTo(5);
		assertThat(V2026.fractionRente(49)).isEqualTo(0.70, within(1e-9));
		assertThat(V2026.fractionRente(55)).isEqualTo(0.50, within(1e-9));
		assertThat(V2026.fractionRente(64)).isEqualTo(0.40, within(1e-9));
		assertThat(V2026.fractionRente(72)).isEqualTo(0.30, within(1e-9));
		assertThat(V2026.pass(2040)).isEqualTo(48060, within(1e-9));
		assertThat(V2026.tauxForfaitaire() + V2026.tauxPrelevementsSociaux()).isEqualTo(0.314, within(1e-9));
		assertThat(V2026.abattementRente()).isEqualTo(0.10, within(1e-9));
	}

	@Test
	@DisplayName("Impôt au barème par le quotient familial ; revenu nul → 0")
	void impotBareme() {
		List<BaremesImpot.Tranche> bareme = List.of(new BaremesImpot.Tranche(0, 0), new BaremesImpot.Tranche(11601, 11),
				new BaremesImpot.Tranche(29580, 30), new BaremesImpot.Tranche(84578, 41),
				new BaremesImpot.Tranche(181918, 45));
		assertThat(FiscalitePer.impotBareme(40000, 1, bareme) - FiscalitePer.impotBareme(35000, 1, bareme))
				.isEqualTo(1500, within(1e-6));
		assertThat(FiscalitePer.impotBareme(80000, 2, bareme)).isEqualTo(2 * FiscalitePer.impotBareme(40000, 1, bareme),
				within(1e-6));
		assertThat(FiscalitePer.impotBareme(200000, 1, bareme)).isGreaterThan(0);
		assertThat(FiscalitePer.impotBareme(-5, 1, bareme)).isZero();
	}

	@Test
	@DisplayName("Version en vigueur, versions, ajout journalisé ; date prise → 409 ; valeur invalide → 400")
	void versions() {
		FiscalitePer.Valeurs future = new FiscalitePer.Valeurs(LocalDate.of(2027, 1, 1), V2026.passParAnnee(),
				V2026.reportParAnneePlafond(), V2026.tauxPlafondPct(), V2026.passMax(), 70, V2026.tauxForfaitairePct(),
				V2026.tauxPrelevementsSociauxPct(), V2026.abattementRentePct(), V2026.fractionRenteParAge());
		when(versions.findAllByOrderByDebutValiditeDesc())
				.thenReturn(List.of(new ParametreFiscalPer(future, null), new ParametreFiscalPer(V2026, null)));
		assertThat(fiscalite.enVigueur()).isEqualTo(V2026);
		assertThat(fiscalite.versions()).containsExactly(future, V2026);
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2020, 1, 1));
		assertThat(fiscalite.enVigueur()).isEqualTo(V2026);

		when(versions.saveAndFlush(any())).thenAnswer(appel -> appel.getArgument(0));
		assertThat(fiscalite.ajouter(future)).isEqualTo(future);
		verify(journal).enregistrer(eq(FiscalitePer.PAGE), eq("Fiscalité du PER"), eq("—"), eq("version du 2027-01-01"));
		when(versions.existsByDebutValidite(future.debutValidite())).thenReturn(true);
		assertThatThrownBy(() -> fiscalite.ajouter(future)).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.CONFLICT));

		FiscalitePer.Valeurs malEcrite = new FiscalitePer.Valeurs(LocalDate.of(2028, 1, 1), "2026:48060",
				V2026.reportParAnneePlafond(), V2026.tauxPlafondPct(), V2026.passMax(), 70, V2026.tauxForfaitairePct(),
				V2026.tauxPrelevementsSociauxPct(), V2026.abattementRentePct(), V2026.fractionRenteParAge());
		FiscalitePer.Valeurs age = new FiscalitePer.Valeurs(LocalDate.of(2028, 1, 1), V2026.passParAnnee(),
				V2026.reportParAnneePlafond(), V2026.tauxPlafondPct(), BigDecimal.ZERO, 10, V2026.tauxForfaitairePct(),
				V2026.tauxPrelevementsSociauxPct(), V2026.abattementRentePct(), V2026.fractionRenteParAge());
		List.of(malEcrite, age).forEach(v -> assertThatThrownBy(() -> fiscalite.ajouter(v))
				.isInstanceOfSatisfying(DemandeRefusee.class, r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST)));
		assertThatThrownBy(() -> fiscalite.ajouter(null)).isInstanceOf(DemandeRefusee.class);

		when(versions.findAllByOrderByDebutValiditeDesc()).thenReturn(List.of());
		assertThatThrownBy(fiscalite::enVigueur).isInstanceOf(IllegalStateException.class);
	}

}
