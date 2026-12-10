package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.tarifs.ParametresTarifaires;

// CU-467 : page /test/parametres, « Revenir aux valeurs par défaut » et journal avant / après.
class ParametresParDefautTest {

	@Test
	@DisplayName("Grille et quotas modifiés : journal avant / après, puis retour aux valeurs par défaut (fonds en euros inchangé)")
	void valeursParDefaut() {
		GrilleHorizonPerRepository grille = mock(GrilleHorizonPerRepository.class);
		QuotaNonCoteAvRepository quotas = mock(QuotaNonCoteAvRepository.class);
		DateMetier dateMetier = mock(DateMetier.class);
		JournalRecette journal = mock(JournalRecette.class);
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 11, 30, 15, 0, 0, 0, DateMetier.PARIS));
		OffsetDateTime avant = OffsetDateTime.parse("2026-11-26T21:36:14+01:00");
		GrilleHorizonPer ligne = new GrilleHorizonPer(ProfilGestion.DYNAMIQUE, 10, new BigDecimal("10.00"),
				new BigDecimal("8.00"), avant);
		ReflectionTestUtils.setField(ligne, "id", 12L);
		GrilleHorizonPer inchangee = new GrilleHorizonPer(ProfilGestion.PRUDENT, 0, new BigDecimal("90"), BigDecimal.ZERO,
				avant);
		QuotaNonCoteAv quota = new QuotaNonCoteAv(ProfilGestion.DYNAMIQUE, new BigDecimal("8.00"), avant);
		QuotaNonCoteAv quotaInchange = new QuotaNonCoteAv(ProfilGestion.PRUDENT, BigDecimal.ZERO, avant);
		when(grille.findAll()).thenReturn(List.of(ligne, inchangee));
		when(grille.findById(12L)).thenReturn(Optional.of(ligne));
		when(quotas.findAll()).thenReturn(List.of(quota, quotaInchange));
		when(quotas.findById(ProfilGestion.DYNAMIQUE)).thenReturn(Optional.of(quota));
		ParametreGestionLibreRepository gestionLibre = mock(ParametreGestionLibreRepository.class);
		ParametreGestionLibre minimum = new ParametreGestionLibre(new BigDecimal("50.00"), avant);
		when(gestionLibre.findById(ParametreGestionLibre.UNIQUE)).thenReturn(Optional.of(minimum));
		ParametresGestion parametres = new ParametresGestion(grille, quotas, mock(ParametreMandatRepository.class),
				mock(ContratGestionRepository.class), dateMetier, journal,
				mock(ParametresTarifaires.class), gestionLibre);

		parametres.modifierGrille(12L, new BigDecimal("25.00"), new BigDecimal("12.00"), null);
		parametres.modifierQuota(ProfilGestion.DYNAMIQUE, new BigDecimal("15.00"), null);
		verify(journal).enregistrer("/test/parametres", "Grille PER, DYNAMIQUE, à partir de 10 ans",
				"faible risque 10.00 %, non coté 8.00 %, fonds en euros 0 %",
				"faible risque 25.00 %, non coté 12.00 %, fonds en euros 0 %");
		verify(journal).enregistrer("/test/parametres", "Quota de non coté AV, DYNAMIQUE",
				"non coté 8.00 %, fonds en euros 0 %", "non coté 15.00 %, fonds en euros 0 %");
		// GL-01 (CU-525) : minimum par support de la gestion libre, modifiable sans changer le code.
		parametres.modifierMinimumParSupport(new BigDecimal("75"));
		assertThat(minimum.getMinimumParSupport()).isEqualByComparingTo("75");
		verify(journal).enregistrer("/test/parametres", "Gestion libre, minimum par support",
				"minimum par support 50.00 €", "minimum par support 75.00 €");
		assertThatThrownBy(() -> parametres.modifierMinimumParSupport(new BigDecimal("-1")))
				.hasMessage("Le minimum par support doit être positif, en euros et centimes.");

		parametres.revenirAuxValeursParDefaut();

		assertThat(ligne.getPartMinFaibleRisquePct()).isEqualByComparingTo("10");
		assertThat(ligne.getPartMinNonCotePct()).isEqualByComparingTo("8");
		assertThat(quota.getPartMinNonCotePct()).isEqualByComparingTo("8");
		assertThat(minimum.getMinimumParSupport()).isEqualByComparingTo("50");
		// Déjà aux valeurs par défaut : rien de plus à modifier ni à journaliser.
		parametres.revenirAuxValeursParDefaut();
		verify(journal, times(6)).enregistrer(eq("/test/parametres"), any(), any(), any());
	}

	@Test
	@DisplayName("CU-544 : seule la part du fonds en euros a changé ; « Revenir aux valeurs par défaut » la remet "
			+ "(75 % au PER, 25 % en assurance vie), sans défaut connu elle reste telle quelle")
	void fondsEurosParDefaut() {
		GrilleHorizonPerRepository grille = mock(GrilleHorizonPerRepository.class);
		QuotaNonCoteAvRepository quotas = mock(QuotaNonCoteAvRepository.class);
		DateMetier dateMetier = mock(DateMetier.class);
		JournalRecette journal = mock(JournalRecette.class);
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 10, 15, 0, 0, 0, DateMetier.PARIS));
		OffsetDateTime avant = OffsetDateTime.parse("2026-12-10T10:00:00+01:00");
		GrilleHorizonPer ligne = new GrilleHorizonPer(ProfilGestion.PRUDENT, 2, new BigDecimal("70"), BigDecimal.ONE,
				avant);
		ReflectionTestUtils.setField(ligne, "id", 2L);
		ReflectionTestUtils.setField(ligne, "defautFondsEurosPct", new BigDecimal("75.00"));
		ligne.fondsEuros(new BigDecimal("60"));
		GrilleHorizonPer sansDefaut = new GrilleHorizonPer(ProfilGestion.PRUDENT, 0, new BigDecimal("90"),
				BigDecimal.ZERO, avant);
		sansDefaut.fondsEuros(new BigDecimal("40"));
		QuotaNonCoteAv quota = new QuotaNonCoteAv(ProfilGestion.DYNAMIQUE, new BigDecimal("8"), avant);
		ReflectionTestUtils.setField(quota, "defautFondsEurosPct", new BigDecimal("25.00"));
		quota.fondsEuros(BigDecimal.ZERO);
		when(grille.findAll()).thenReturn(List.of(ligne, sansDefaut));
		when(grille.findById(2L)).thenReturn(Optional.of(ligne));
		when(quotas.findAll()).thenReturn(List.of(quota));
		when(quotas.findById(ProfilGestion.DYNAMIQUE)).thenReturn(Optional.of(quota));
		ParametreGestionLibreRepository gestionLibre = mock(ParametreGestionLibreRepository.class);
		when(gestionLibre.findById(ParametreGestionLibre.UNIQUE))
				.thenReturn(Optional.of(new ParametreGestionLibre(new BigDecimal("50.00"), avant)));
		ParametresGestion parametres = new ParametresGestion(grille, quotas, mock(ParametreMandatRepository.class),
				mock(ContratGestionRepository.class), dateMetier, journal, mock(ParametresTarifaires.class),
				gestionLibre);

		parametres.revenirAuxValeursParDefaut();

		assertThat(ligne.getPartFondsEurosPct()).isEqualByComparingTo("75");
		assertThat(sansDefaut.getPartFondsEurosPct()).isEqualByComparingTo("40");
		assertThat(quota.getPartFondsEurosPct()).isEqualByComparingTo("25");
		verify(journal).enregistrer("/test/parametres", "Quota de non coté AV, DYNAMIQUE",
				"non coté 8 %, fonds en euros 0 %", "non coté 8 %, fonds en euros 25.00 %");
		verify(journal, times(2)).enregistrer(eq("/test/parametres"), any(), any(), any());
	}

}
