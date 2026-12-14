package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import com.example.compteunique.credit.TauxUsure.Etat;
import com.example.compteunique.credit.TauxUsure.TauxInvalide;
import com.example.compteunique.credit.TauxUsure.TauxUsureNonModifiable;
import com.example.compteunique.credit.TauxUsureController.NouveauTaux;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;

// CU-374 : taux d'usure de test. Critère 4 (contrôle du TAEG avec le taux de test) : le contrôle viendra avec l'offre
// de prêt (CU-368), qui lira TauxUsure.enVigueur() ; ici, enVigueur() renvoie bien le taux de test.
class TauxUsureTest {

	private static final BigDecimal OFFICIEL = new BigDecimal("8.00");

	private final ReglageTauxUsureRepository reglages = mock(ReglageTauxUsureRepository.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private ReglageTauxUsure reglage;

	@BeforeEach
	void baseEnMemoire() {
		when(reglages.findById(ReglageTauxUsure.ID_UNIQUE)).thenAnswer(appel -> Optional.ofNullable(reglage));
		when(reglages.save(any())).thenAnswer(appel -> reglage = appel.getArgument(0));
		doAnswer(appel -> reglage = null).when(reglages).deleteById(ReglageTauxUsure.ID_UNIQUE);
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, DateMetier.PARIS));
	}

	private TauxUsure enTest() {
		return new TauxUsure(reglages, journal, dateMetier, OFFICIEL, true);
	}

	private TauxUsure enProduction() {
		return new TauxUsure(reglages, journal, dateMetier, OFFICIEL, false);
	}

	@Test
	@DisplayName("Sans taux de test, le taux en vigueur est le taux officiel")
	void sansTauxDeTestCestLeTauxOfficiel() {
		TauxUsure taux = enTest();

		assertThat(taux.enVigueur()).isEqualByComparingTo("8.00");
		assertThat(taux.etat()).isEqualTo(new Etat(OFFICIEL, OFFICIEL, false, true));
	}

	@Test
	@DisplayName("Étant donné un environnement de test, quand la testeuse fixe un taux de test, alors le contrôle "
			+ "du TAEG l'utilise et le changement est noté dans le journal de recette")
	void unTauxDeTestEstAppliqueEtJournalise() {
		TauxUsure taux = enTest();

		Etat etat = taux.fixer(new BigDecimal("21.5"));

		assertThat(etat).isEqualTo(new Etat(new BigDecimal("21.50"), OFFICIEL, true, true));
		assertThat(taux.enVigueur()).isEqualByComparingTo("21.50");
		verify(journal).enregistrer("/test/parametres", "Taux d'usure", "8,00 % (officiel)", "21,50 %");

		taux.fixer(new BigDecimal("3"));

		assertThat(taux.enVigueur()).isEqualByComparingTo("3.00");
		verify(journal).enregistrer("/test/parametres", "Taux d'usure", "21,50 %", "3,00 %");
	}

	@Test
	@DisplayName("Revenir au taux officiel supprime le taux de test et le note dans le journal")
	void revenirAuTauxOfficiel() {
		TauxUsure taux = enTest();
		taux.fixer(new BigDecimal("12.34"));

		Etat etat = taux.revenirAuTauxOfficiel();

		assertThat(etat).isEqualTo(new Etat(OFFICIEL, OFFICIEL, false, true));
		assertThat(taux.enVigueur()).isEqualByComparingTo("8.00");
		verify(journal).enregistrer("/test/parametres", "Taux d'usure", "12,34 %", "8,00 % (officiel)");
	}

	@Test
	@DisplayName("Revenir au taux officiel quand on y est déjà ne note rien")
	void revenirSansTauxDeTestNeNoteRien() {
		enTest().revenirAuTauxOfficiel();

		verify(reglages, never()).deleteById(any());
		verifyNoInteractions(journal);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "100.01", "8.123" })
	@DisplayName("Un taux nul, négatif, au-delà de 100 % ou à plus de deux décimales est refusé")
	void tauxInvalideRefuse(String saisie) {
		TauxUsure taux = enTest();

		assertThatThrownBy(() -> taux.fixer(new BigDecimal(saisie))).isInstanceOf(TauxInvalide.class);
		assertThatThrownBy(() -> taux.fixer(null)).isInstanceOf(TauxInvalide.class);
		verify(reglages, never()).save(any());
		verifyNoInteractions(journal);
	}

	@Test
	@DisplayName("Les bornes 0,01 % et 100 % sont acceptées")
	void bornesAcceptees() {
		TauxUsure taux = enTest();

		assertThat(taux.fixer(new BigDecimal("0.01")).tauxPct()).isEqualByComparingTo("0.01");
		assertThat(taux.fixer(new BigDecimal("100")).tauxPct()).isEqualByComparingTo("100.00");
	}

	@Test
	@DisplayName("Étant donné l'environnement de production, quand quelqu'un tente de fixer un taux d'usure de test, "
			+ "alors l'action est refusée")
	void enProductionLeChangementEstRefuse() {
		TauxUsure production = enProduction();

		assertThatThrownBy(() -> production.fixer(new BigDecimal("21.5"))).isInstanceOf(TauxUsureNonModifiable.class);
		assertThatThrownBy(production::revenirAuTauxOfficiel).isInstanceOf(TauxUsureNonModifiable.class);
		verify(reglages, never()).save(any());
		verify(journal, never()).enregistrer(anyString(), anyString(), any(), any());
	}

	@Test
	@DisplayName("En production, un taux de test resté en base n'est jamais appliqué")
	void enProductionUnReglageRestantEstIgnore() {
		enTest().fixer(new BigDecimal("21.5"));

		TauxUsure production = enProduction();

		assertThat(production.enVigueur()).isEqualByComparingTo("8.00");
		assertThat(production.etat()).isEqualTo(new Etat(OFFICIEL, OFFICIEL, false, false));
	}

	@Test
	@DisplayName("La page de test reçoit 403 en production et 400 pour un taux invalide, avec un message clair")
	void reponsesDeLaRoute() {
		TauxUsureController production = new TauxUsureController(enProduction());
		TauxUsureController test = new TauxUsureController(enTest());

		var refus = production.nonModifiable(new TauxUsureNonModifiable());
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus.getBody().message()).contains("ne peut pas être modifié");
		var invalide = test.invalide(new TauxInvalide());
		assertThat(invalide.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(invalide.getBody().message()).contains("entre 0,01 et 100 %");

		assertThat(test.fixer(new NouveauTaux(new BigDecimal("15"))).tauxDeTest()).isTrue();
		assertThat(test.lire().tauxPct()).isEqualByComparingTo("15.00");
		assertThat(test.revenirAuTauxOfficiel().tauxDeTest()).isFalse();
		assertThatThrownBy(() -> test.fixer(null)).isInstanceOf(TauxInvalide.class);
	}

}
