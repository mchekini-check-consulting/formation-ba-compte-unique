package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
import org.springframework.http.HttpStatus;

import com.example.compteunique.credit.TauxCredit.Taux;
import com.example.compteunique.credit.TauxCredit.TauxCreditInvalide;
import com.example.compteunique.credit.TauxCredit.TauxCreditNonModifiable;
import com.example.compteunique.credit.TauxCreditController.NouveauxTaux;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;

// CU-355 : taux du crédit (valeurs provisoires 5,50 % et 0,30 %), modifiables en test sur /test/parametres.
class TauxCreditTest {

	private static final Taux PRODUIT = new Taux(new BigDecimal("5.50"), new BigDecimal("0.30"));

	private final ReglageTauxCreditRepository reglages = mock(ReglageTauxCreditRepository.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private ReglageTauxCredit reglage;

	@BeforeEach
	void baseEnMemoire() {
		when(reglages.findById(ReglageTauxCredit.ID_UNIQUE)).thenAnswer(appel -> Optional.ofNullable(reglage));
		when(reglages.save(any())).thenAnswer(appel -> reglage = appel.getArgument(0));
		doAnswer(appel -> reglage = null).when(reglages).deleteById(ReglageTauxCredit.ID_UNIQUE);
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, DateMetier.PARIS));
	}

	private TauxCredit enTest() {
		return new TauxCredit(reglages, journal, dateMetier, new BigDecimal("5.5"), new BigDecimal("0.3"), true);
	}

	private TauxCredit enProduction() {
		return new TauxCredit(reglages, journal, dateMetier, new BigDecimal("5.5"), new BigDecimal("0.3"), false);
	}

	@Test
	@DisplayName("Sans taux de test : taux du produit")
	void tauxDuProduit() {
		assertThat(enTest().enVigueur()).isEqualTo(PRODUIT);
		assertThat(enTest().etat().tauxDeTest()).isFalse();
	}

	@Test
	@DisplayName("La testeuse fixe des taux de test, le simulateur les utilise ; retour aux taux du produit ; journal")
	void fixerPuisRevenir() {
		TauxCredit taux = enTest();

		var etat = taux.fixer(new BigDecimal("7"), BigDecimal.ZERO);

		assertThat(etat.tauxDeTest()).isTrue();
		assertThat(taux.enVigueur()).isEqualTo(new Taux(new BigDecimal("7.00"), new BigDecimal("0.00")));
		verify(journal).enregistrer("/test/parametres", TauxCredit.OBJET, PRODUIT,
				new Taux(new BigDecimal("7.00"), new BigDecimal("0.00")));
		assertThat(PRODUIT).hasToString("5,50 % / 0,30 %");

		assertThat(taux.revenirAuxTauxDuProduit().tauxDeTest()).isFalse();
		assertThat(taux.enVigueur()).isEqualTo(PRODUIT);
		verify(journal).enregistrer("/test/parametres", TauxCredit.OBJET,
				new Taux(new BigDecimal("7.00"), new BigDecimal("0.00")), "5,50 % / 0,30 % (taux du produit)");
	}

	@Test
	@DisplayName("Revenir aux taux du produit quand on y est déjà ne note rien")
	void revenirSansTauxDeTest() {
		enTest().revenirAuxTauxDuProduit();

		verify(reglages, never()).deleteById(any());
		verifyNoInteractions(journal);
	}

	@Test
	@DisplayName("Taux absent, négatif, au-delà de 100 % ou à plus de deux décimales : refusé")
	void invalides() {
		TauxCredit taux = enTest();
		for (BigDecimal faux : new BigDecimal[] { null, new BigDecimal("-0.01"), new BigDecimal("100.01"),
				new BigDecimal("5.555") }) {
			assertThatThrownBy(() -> taux.fixer(faux, BigDecimal.ONE)).isInstanceOf(TauxCreditInvalide.class);
			assertThatThrownBy(() -> taux.fixer(BigDecimal.ONE, faux)).isInstanceOf(TauxCreditInvalide.class);
		}
		verifyNoInteractions(journal);
	}

	@Test
	@DisplayName("En preprod et prod : changement refusé, taux de test resté en base ignoré")
	void refuseEnProduction() {
		enTest().fixer(new BigDecimal("7"), BigDecimal.ONE);
		TauxCredit production = enProduction();

		assertThat(production.enVigueur()).isEqualTo(PRODUIT);
		assertThatThrownBy(() -> production.fixer(BigDecimal.ONE, BigDecimal.ONE))
				.isInstanceOf(TauxCreditNonModifiable.class);
		assertThatThrownBy(production::revenirAuxTauxDuProduit).isInstanceOf(TauxCreditNonModifiable.class);
	}

	@Test
	@DisplayName("Routes de test : lecture, changement, retour, refus 400 et 403")
	void routes() {
		var controleur = new TauxCreditController(enTest());

		assertThat(controleur.fixer(new NouveauxTaux(new BigDecimal("6"), new BigDecimal("0.5"))).tauxDeTest()).isTrue();
		assertThat(controleur.lire().enVigueur().tauxNominalPct()).isEqualByComparingTo("6");
		assertThat(controleur.revenirAuxTauxDuProduit().tauxDeTest()).isFalse();
		assertThatThrownBy(() -> controleur.fixer(null)).isInstanceOf(TauxCreditInvalide.class);
		assertThat(controleur.invalide(new TauxCreditInvalide()).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var refus = controleur.nonModifiable(new TauxCreditNonModifiable());
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus.getBody().message()).contains("ne peuvent pas être modifiés");
	}

}
