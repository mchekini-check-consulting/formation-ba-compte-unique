package com.example.compteunique.simulateurav;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.simulateurav.ParametresSimulateurAv.Valeurs;

// CU-548 (AV-18) : hypothèses et limites datées du simulateur, ajoutées sans jamais être modifiées.
class ParametresSimulateurAvTest {

	private static final Valeurs V2026 = SimulateurAssuranceVieTest.HYPOTHESES;

	private final ParametreSimulateurAvRepository versions = mock(ParametreSimulateurAvRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final ParametresSimulateurAv parametres = new ParametresSimulateurAv(versions, dateMetier, journal);

	@BeforeEach
	void contexte() {
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 17));
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 17, 10, 0, 0, 0, DateMetier.PARIS));
	}

	private static Valeurs avec(LocalDate debut, String rendementPrudent, String fraisDefaut, String minimum,
			int dureeMin, int dureeMax, boolean valide) {
		return new Valeurs(debut, rendementPrudent == null ? null : new BigDecimal(rendementPrudent),
				V2026.rendementUcEquilibrePct(), V2026.rendementUcDynamiquePct(), V2026.rendementUcLibrePct(),
				new BigDecimal(fraisDefaut), new BigDecimal(minimum), V2026.versementMax(), dureeMin, dureeMax,
				V2026.rendementMaxPct(), V2026.fraisMaxPct(), V2026.fraisVersementMaxPct(), valide);
	}

	@Test
	@DisplayName("Rendement des unités de compte par profil ; sans profil : gestion libre")
	void rendementParProfil() {
		assertThat(V2026.rendementUcPct(ProfilGestion.PRUDENT)).isEqualByComparingTo("3");
		assertThat(V2026.rendementUcPct(ProfilGestion.EQUILIBRE)).isEqualByComparingTo("4");
		assertThat(V2026.rendementUcPct(ProfilGestion.DYNAMIQUE)).isEqualByComparingTo("5");
		assertThat(V2026.rendementUcPct(null)).isEqualByComparingTo("4");
	}

	@Test
	@DisplayName("Version en vigueur : la plus récente déjà commencée ; avant la première, la première")
	void enVigueur() {
		Valeurs future = avec(LocalDate.of(2027, 6, 1), "2.5", "0.65", "100", 1, 30, true);
		when(versions.findAllByOrderByDebutValiditeDesc())
				.thenReturn(List.of(new ParametreSimulateurAv(future, null), new ParametreSimulateurAv(V2026, null)));

		assertThat(parametres.enVigueur()).isEqualTo(V2026);
		assertThat(parametres.versions()).containsExactly(future, V2026);

		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2025, 1, 1));
		assertThat(parametres.enVigueur()).isEqualTo(V2026);

		when(versions.findAllByOrderByDebutValiditeDesc()).thenReturn(List.of());
		assertThatThrownBy(parametres::enVigueur).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("Ajout d'une version datée, journalisée ; une date déjà prise est refusée (409)")
	void ajouter() {
		Valeurs validee = avec(LocalDate.of(2027, 1, 1), "3", "0.65", "100", 1, 30, true);
		when(versions.saveAndFlush(any())).thenAnswer(appel -> appel.getArgument(0));

		assertThat(parametres.ajouter(validee)).isEqualTo(validee);
		verify(journal).enregistrer(eq(ParametresSimulateurAv.PAGE), eq("Simulateur d'assurance vie"), eq("—"),
				eq("version du 2027-01-01, validée par la conformité"));
		parametres.ajouter(avec(LocalDate.of(2027, 2, 1), "3", "0.65", "100", 1, 30, false));
		verify(journal).enregistrer(eq(ParametresSimulateurAv.PAGE), eq("Simulateur d'assurance vie"), eq("—"),
				eq("version du 2027-02-01, provisoire"));

		when(versions.existsByDebutValidite(validee.debutValidite())).thenReturn(true);
		assertThatThrownBy(() -> parametres.ajouter(validee)).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.CONFLICT));
	}

	@Test
	@DisplayName("Ajout refusé (400) : valeur manquante, rendement au-dessus du maximum, minimum nul, durées incohérentes")
	void ajoutRefuse() {
		LocalDate d = LocalDate.of(2027, 1, 1);
		List<Valeurs> invalides = List.of(avec(null, "3", "0.65", "100", 1, 30, false),
				avec(d, null, "0.65", "100", 1, 30, false), avec(d, "9", "0.65", "100", 1, 30, false),
				avec(d, "3", "5.5", "100", 1, 30, false), avec(d, "3", "0.65", "0", 1, 30, false),
				avec(d, "3", "0.65", "20000000", 1, 30, false), avec(d, "3", "0.65", "100", 0, 30, false),
				avec(d, "3", "0.65", "100", 10, 5, false), avec(d, "3", "0.65", "100", 1, 100, false),
				new Valeurs(d, V2026.rendementUcPrudentPct(), V2026.rendementUcEquilibrePct(),
						V2026.rendementUcDynamiquePct(), V2026.rendementUcLibrePct(), V2026.fraisFondsEurosDefautPct(),
						V2026.versementInitialMin(), V2026.versementMax(), 1, 30, new BigDecimal("101"),
						V2026.fraisMaxPct(), V2026.fraisVersementMaxPct(), false),
				new Valeurs(d, V2026.rendementUcPrudentPct(), V2026.rendementUcEquilibrePct(),
						V2026.rendementUcDynamiquePct(), V2026.rendementUcLibrePct(), V2026.fraisFondsEurosDefautPct(),
						V2026.versementInitialMin(), V2026.versementMax(), 1, 30, V2026.rendementMaxPct(),
						V2026.fraisMaxPct(), null, false));

		assertThatThrownBy(() -> parametres.ajouter(null)).isInstanceOf(DemandeRefusee.class);
		invalides.forEach(v -> assertThatThrownBy(() -> parametres.ajouter(v)).as(v.toString())
				.isInstanceOfSatisfying(DemandeRefusee.class,
						r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST)));
		verify(versions, never()).saveAndFlush(any());
	}

}
