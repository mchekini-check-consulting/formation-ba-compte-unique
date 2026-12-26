package com.example.compteunique.simulateurper;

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
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.simulateurper.ParametresSimulateurPer.Valeurs;

// CU-555 à CU-557 : hypothèses et limites datées du simulateur PER, ajoutées sans jamais être modifiées.
class ParametresSimulateurPerTest {

	private static final Valeurs V2026 = SimulateurPerTest.HYPOTHESES;

	private final ParametreSimulateurPerRepository versions = mock(ParametreSimulateurPerRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final ParametresSimulateurPer parametres = new ParametresSimulateurPer(versions, dateMetier, journal);

	@BeforeEach
	void contexte() {
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 17));
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 17, 10, 0, 0, 0, DateMetier.PARIS));
	}

	private static Valeurs avec(LocalDate debut, String rendementPrudent, String conversion, int departMin,
			int departDefaut, boolean valide) {
		return new Valeurs(debut, rendementPrudent == null ? null : new BigDecimal(rendementPrudent),
				V2026.rendementUcEquilibrePct(), V2026.rendementUcDynamiquePct(), V2026.rendementUcLibrePct(), conversion,
				18, 75, departMin, 75, departDefaut, V2026.versementMax(), V2026.rendementMaxPct(), V2026.fraisMaxPct(),
				V2026.fraisVersementMaxPct(), valide);
	}

	@Test
	@DisplayName("Rendement par profil ; taux de conversion interpolé entre deux âges (63 ans → 3,9 %)")
	void valeurs() {
		assertThat(V2026.rendementUcPct(ProfilGestion.PRUDENT)).isEqualByComparingTo("3");
		assertThat(V2026.rendementUcPct(ProfilGestion.EQUILIBRE)).isEqualByComparingTo("4");
		assertThat(V2026.rendementUcPct(ProfilGestion.DYNAMIQUE)).isEqualByComparingTo("5");
		assertThat(V2026.rendementUcPct(null)).isEqualByComparingTo("4");
		assertThat(V2026.tauxConversion(64)).isEqualTo(0.04, within(1e-9));
		assertThat(V2026.tauxConversion(63)).isEqualTo(0.039, within(1e-9));
		assertThat(V2026.tauxConversion(72)).isEqualTo(0.05 + 2 * 0.009 / 5, within(1e-9));
	}

	@Test
	@DisplayName("Version en vigueur, ajout journalisé (provisoire / validée), date prise → 409, invalide → 400")
	void versions() {
		Valeurs validee = avec(LocalDate.of(2027, 1, 1), "3", V2026.tauxConversionParAge(), 62, 64, true);
		when(versions.findAllByOrderByDebutValiditeDesc())
				.thenReturn(List.of(new ParametreSimulateurPer(validee, null), new ParametreSimulateurPer(V2026, null)));
		assertThat(parametres.enVigueur()).isEqualTo(V2026);
		assertThat(parametres.versions()).containsExactly(validee, V2026);

		when(versions.saveAndFlush(any())).thenAnswer(appel -> appel.getArgument(0));
		assertThat(parametres.ajouter(validee)).isEqualTo(validee);
		verify(journal).enregistrer(eq(ParametresSimulateurPer.PAGE), eq("Simulateur PER"), eq("—"),
				eq("version du 2027-01-01, validée par la conformité"));
		parametres.ajouter(avec(LocalDate.of(2027, 2, 1), "3", V2026.tauxConversionParAge(), 62, 64, false));
		verify(journal).enregistrer(eq(ParametresSimulateurPer.PAGE), eq("Simulateur PER"), eq("—"),
				eq("version du 2027-02-01, provisoire"));
		when(versions.existsByDebutValidite(validee.debutValidite())).thenReturn(true);
		assertThatThrownBy(() -> parametres.ajouter(validee)).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.CONFLICT));

		LocalDate d = LocalDate.of(2028, 1, 1);
		List<Valeurs> invalides = List.of(avec(null, "3", "64=4", 62, 64, false), avec(d, null, "64=4", 62, 64, false),
				avec(d, "9", "64=4", 62, 64, false), avec(d, "3", "64:4", 62, 64, false),
				avec(d, "3", "64=4", 65, 64, false));
		invalides.forEach(v -> assertThatThrownBy(() -> parametres.ajouter(v)).as(v.toString())
				.isInstanceOfSatisfying(DemandeRefusee.class, r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST)));
		assertThatThrownBy(() -> parametres.ajouter(null)).isInstanceOf(DemandeRefusee.class);

		when(versions.findAllByOrderByDebutValiditeDesc()).thenReturn(List.of());
		assertThatThrownBy(parametres::enVigueur).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("Rendement net annuel : 1 000 € versés, 1 100 € reçus un an plus tard → 10 % ; impossible → vide")
	void rendementAnnuel() {
		List<double[]> flux = List.<double[]>of(new double[] { 0, -1000 });
		assertThat(CalculPer.rendementAnnuel(flux, 1100, 12)).isEqualTo(0.10, within(1e-6));
		assertThat(CalculPer.rendementAnnuel(List.<double[]>of(new double[] { 0, 1000 }), 1100, 12)).isNull();
	}

}
