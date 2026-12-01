package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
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
		ParametresGestion parametres = new ParametresGestion(grille, quotas, mock(ParametreMandatRepository.class),
				mock(ContratGestionRepository.class), dateMetier, journal,
				mock(ParametresTarifaires.class));

		parametres.modifierGrille(12L, new BigDecimal("25.00"), new BigDecimal("12.00"), null);
		parametres.modifierQuota(ProfilGestion.DYNAMIQUE, new BigDecimal("15.00"), null);
		verify(journal).enregistrer("/test/parametres", "Grille PER, DYNAMIQUE, à partir de 10 ans",
				"faible risque 10.00 %, non coté 8.00 %, fonds en euros 0 %",
				"faible risque 25.00 %, non coté 12.00 %, fonds en euros 0 %");
		verify(journal).enregistrer("/test/parametres", "Quota de non coté AV, DYNAMIQUE",
				"non coté 8.00 %, fonds en euros 0 %", "non coté 15.00 %, fonds en euros 0 %");

		parametres.revenirAuxValeursParDefaut();

		assertThat(ligne.getPartMinFaibleRisquePct()).isEqualByComparingTo("10");
		assertThat(ligne.getPartMinNonCotePct()).isEqualByComparingTo("8");
		assertThat(quota.getPartMinNonCotePct()).isEqualByComparingTo("8");
		// Déjà aux valeurs par défaut : rien de plus à modifier ni à journaliser.
		parametres.revenirAuxValeursParDefaut();
		verify(journal, times(4)).enregistrer(eq("/test/parametres"), any(), any(), any());
	}

}
