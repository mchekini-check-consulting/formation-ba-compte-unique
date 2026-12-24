package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.credit.Baremes.BaremeIndisponible;
import com.example.compteunique.credit.Baremes.ValeurDeTest;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;

// CU-584 : valeur en vigueur à la date métier, valeurs de test, valeur absente ou périmée.
class BaremesTest {

	private static final TypeBareme USURE = TypeBareme.USURE_IMMO_20_ANS_ET_PLUS;
	private static final LocalDate T4 = LocalDate.of(2026, 10, 1);
	private static final LocalDate FIN_T4 = LocalDate.of(2026, 12, 31);
	private static final LocalDate JANVIER = LocalDate.of(2027, 1, 1);
	private static final LocalDate MARS = LocalDate.of(2027, 3, 31);

	private final List<Bareme> base = new ArrayList<>();
	private final BaremeRepository valeurs = mock(BaremeRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final AlertesEquipe alertes = mock(AlertesEquipe.class);
	private final Baremes baremes = new Baremes(valeurs, dateMetier, journal, alertes, true);

	@BeforeEach
	void contexte() {
		when(valeurs.findByTypeInOrderByDateDebutDescIdDesc(any())).thenAnswer(appel -> {
			Collection<TypeBareme> types = appel.getArgument(0);
			// La plus récente d'abord ; à date égale, la dernière ajoutée d'abord.
			return base.reversed().stream().filter(b -> types.contains(b.getType()))
					.sorted(Comparator.comparing(Bareme::getDateDebut).reversed()).toList();
		});
		when(valeurs.save(any())).thenAnswer(appel -> {
			base.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(valeurs.findByDeTestTrueAndRetireeLeIsNullAndTypeIn(any())).thenAnswer(
				appel -> base.stream().filter(b -> b.isDeTest() && b.getRetireeLe() == null).toList());
		when(valeurs.verrouillerAlerte()).thenReturn(true);
		aujourdhui(LocalDate.of(2026, 12, 23));
		officielle("5.40", T4, FIN_T4);
	}

	private void aujourdhui(LocalDate jour) {
		when(dateMetier.aujourdhui()).thenReturn(jour);
		when(dateMetier.maintenant()).thenReturn(jour.atTime(10, 0).atZone(DateMetier.PARIS));
	}

	private void officielle(String valeur, LocalDate debut, LocalDate fin) {
		base.add(new Bareme(USURE, new BigDecimal(valeur), debut, fin, "Banque de France", false,
				dateMetier.maintenant().toOffsetDateTime()));
	}

	private void deTest(String valeur, LocalDate debut, LocalDate fin) {
		baremes.ajouterValeurDeTest(new ValeurDeTest(USURE, new BigDecimal(valeur), debut, fin));
	}

	private BigDecimal enVigueur() {
		return baremes.exiger(List.of(USURE)).get(USURE);
	}

	@ParameterizedTest
	@CsvSource({ "3000, USURE_CONSO_JUSQU_A_3000", "3000.01, USURE_CONSO_3000_A_6000", "6000, USURE_CONSO_3000_A_6000",
			"6000.01, USURE_CONSO_PLUS_DE_6000" })
	@DisplayName("Seuils du crédit à la consommation : 3 000 € et 6 000 € compris dans la tranche basse")
	void seuilsConso(BigDecimal montant, TypeBareme attendu) {
		assertThat(TypeBareme.usureConso(montant)).isEqualTo(attendu);
	}

	@ParameterizedTest
	@CsvSource({ "9, USURE_IMMO_MOINS_DE_10_ANS,", "10, USURE_IMMO_10_A_20_ANS, TAUX_IMMO_10_A_15_ANS",
			"15, USURE_IMMO_10_A_20_ANS, TAUX_IMMO_10_A_15_ANS", "16, USURE_IMMO_10_A_20_ANS, TAUX_IMMO_15_A_20_ANS",
			"19, USURE_IMMO_10_A_20_ANS, TAUX_IMMO_15_A_20_ANS", "20, USURE_IMMO_20_ANS_ET_PLUS, TAUX_IMMO_15_A_20_ANS",
			"21, USURE_IMMO_20_ANS_ET_PLUS, TAUX_IMMO_20_A_25_ANS", "25, USURE_IMMO_20_ANS_ET_PLUS, TAUX_IMMO_20_A_25_ANS",
			"26, USURE_IMMO_20_ANS_ET_PLUS," })
	@DisplayName("Catégories de l'immobilier selon la durée")
	void categoriesImmo(int duree, TypeBareme usure, TypeBareme taux) {
		assertThat(TypeBareme.usureImmo(duree)).isEqualTo(usure);
		if (taux == null) {
			assertThatThrownBy(() -> TypeBareme.tauxImmo(duree)).isInstanceOf(IllegalArgumentException.class);
		} else {
			assertThat(TypeBareme.tauxImmo(duree)).isEqualTo(taux);
		}
	}

	@Test
	@DisplayName("Changement de trimestre : la nouvelle valeur s'applique au 01/01/2027, l'ancienne reste dans l'historique")
	void changementDeTrimestre() {
		officielle("5.55", JANVIER, MARS);
		assertThat(enVigueur()).isEqualByComparingTo("5.40");
		aujourdhui(FIN_T4);
		assertThat(enVigueur()).isEqualByComparingTo("5.40");
		aujourdhui(JANVIER);
		assertThat(enVigueur()).isEqualByComparingTo("5.55");
		assertThat(baremes.historique()).hasSize(2).filteredOn(Baremes.Ligne::enVigueur).singleElement()
				.satisfies(l -> assertThat(l.valeur()).isEqualByComparingTo("5.55"));
	}

	@Test
	@DisplayName("Valeur périmée ou absente : aucun résultat, alerte sans donnée personnelle ; rien si une autre demande alerte")
	void perimeeOuAbsente() {
		aujourdhui(JANVIER);
		assertThatThrownBy(this::enVigueur).isInstanceOf(BaremeIndisponible.class)
				.hasMessage("Le simulateur est momentanément indisponible.");
		verify(alertes).signalerUneFois(Baremes.ORIGINE_ALERTE,
				"Simulateur indisponible, valeur absente ou périmée : USURE_IMMO_20_ANS_ET_PLUS (fin le 31/12/2026)");
		assertThatThrownBy(() -> baremes.exiger(List.of(TypeBareme.GARANTIE_IMMO)))
				.isInstanceOf(BaremeIndisponible.class);
		verify(alertes).signalerUneFois(eq(Baremes.ORIGINE_ALERTE), contains("GARANTIE_IMMO (absente)"));

		when(valeurs.verrouillerAlerte()).thenReturn(false);
		assertThatThrownBy(() -> baremes.exiger(List.of(TypeBareme.ASSURANCE_IMMO)))
				.isInstanceOf(BaremeIndisponible.class);
		verify(alertes, never()).signalerUneFois(anyString(), contains("ASSURANCE_IMMO"));
	}

	@Test
	@DisplayName("Une valeur terminée n'est jamais remplacée par une plus ancienne sans fin")
	void jamaisUnePlusAncienne() {
		officielle("9.99", LocalDate.of(2026, 1, 1), null);
		aujourdhui(JANVIER);
		assertThatThrownBy(this::enVigueur).isInstanceOf(BaremeIndisponible.class);
	}

	@Test
	@DisplayName("Valeur de test : prioritaire, notée au journal, puis retirée au retour aux valeurs officielles")
	void valeurDeTestPuisOfficielle() {
		deTest("4.00", LocalDate.of(2026, 12, 1), MARS);
		assertThat(enVigueur()).isEqualByComparingTo("4.00");
		verify(journal).enregistrer("/test/parametres", USURE.getLibelle(),
				"5,40 % (officielle, du 01/10/2026 au 31/12/2026)", "4,00 % (valeur de test, du 01/12/2026 au 31/03/2027)");

		var lignes = baremes.revenirAuxValeursOfficielles();
		assertThat(enVigueur()).isEqualByComparingTo("5.40");
		assertThat(lignes).hasSize(2).anySatisfy(l -> {
			assertThat(l.deTest()).isTrue();
			assertThat(l.retiree()).isTrue();
			assertThat(l.source()).isEqualTo("Valeur de test");
		});
		verify(journal).enregistrer("/test/parametres", "Barèmes de crédit", "1 valeur(s) de test",
				"valeurs officielles");
		baremes.revenirAuxValeursOfficielles();
		verify(journal).enregistrer(any(), eq("Barèmes de crédit"), any(), any());
	}

	@Test
	@DisplayName("Valeur de test active, puis valeur officielle du 01/01/2027 ajoutée : l'officielle s'applique")
	void officiellePosterieureAuTest() {
		deTest("4.00", LocalDate.of(2026, 12, 1), MARS);
		aujourdhui(JANVIER);
		assertThat(enVigueur()).isEqualByComparingTo("4.00");
		officielle("5.55", JANVIER, MARS);
		assertThat(enVigueur()).isEqualByComparingTo("5.55");
		// Un nouveau test ajouté pendant cette période officielle redevient prioritaire.
		aujourdhui(LocalDate.of(2027, 1, 15));
		deTest("4.10", LocalDate.of(2027, 1, 1), MARS);
		assertThat(enVigueur()).isEqualByComparingTo("4.10");
	}

	@Test
	@DisplayName("Une valeur de test terminée ou pas encore commencée ne s'applique pas")
	void testHorsPeriode() {
		deTest("4.00", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 22));
		deTest("4.20", LocalDate.of(2026, 12, 24), MARS);
		assertThat(enVigueur()).isEqualByComparingTo("5.40");
	}

	@Test
	@DisplayName("Saisie de test refusée : fin absente ou avant le début, valeur hors limites")
	void saisieRefusee() {
		for (ValeurDeTest v : new ValeurDeTest[] { null, new ValeurDeTest(USURE, BigDecimal.ONE, T4, null),
				new ValeurDeTest(USURE, BigDecimal.ONE, null, FIN_T4), new ValeurDeTest(null, BigDecimal.ONE, T4, FIN_T4),
				new ValeurDeTest(USURE, null, T4, FIN_T4), new ValeurDeTest(USURE, BigDecimal.ONE, FIN_T4, T4),
				new ValeurDeTest(USURE, new BigDecimal("100.01"), T4, FIN_T4),
				new ValeurDeTest(USURE, new BigDecimal("-1"), T4, FIN_T4),
				new ValeurDeTest(USURE, new BigDecimal("1.234"), T4, FIN_T4),
				new ValeurDeTest(TypeBareme.FRAIS_DOSSIER_IMMO, new BigDecimal("1000001"), T4, FIN_T4) }) {
			assertThatThrownBy(() -> baremes.ajouterValeurDeTest(v)).isInstanceOf(DemandeRefusee.class);
		}
		verify(valeurs, never()).save(any());
		assertThat(baremes.ajouterValeurDeTest(
				new ValeurDeTest(TypeBareme.FRAIS_DOSSIER_IMMO, new BigDecimal("1200"), T4, FIN_T4)).enEuros()).isTrue();
		verify(journal).enregistrer("/test/parametres", "Frais de dossier immobilier", "aucune valeur en vigueur",
				"1200,00 € (valeur de test, du 01/10/2026 au 31/12/2026)");
	}

	@Test
	@DisplayName("CU-590 : trois décimales pour un taux des frais de notaire (0,715 %), jamais quatre")
	void troisDecimalesPourLeNotaire() {
		TypeBareme neuf = TypeBareme.NOTAIRE_TAXES_NEUF;
		baremes.ajouterValeurDeTest(new ValeurDeTest(neuf, new BigDecimal("0.715"), T4, FIN_T4));
		verify(valeurs).save(any());
		ValeurDeTest quatre = new ValeurDeTest(neuf, new BigDecimal("0.7151"), T4, FIN_T4);
		assertThatThrownBy(() -> baremes.ajouterValeurDeTest(quatre))
				.hasMessage("Saisissez un taux entre 0 et 100 %, à trois décimales au plus.");
	}

	@ParameterizedTest
	@EnumSource(TypeBareme.class)
	@DisplayName("0 % refusé pour chaque taux d'usure ; 0 accepté pour l'assurance, les frais de dossier et la garantie")
	void zeroRefusePourUnTauxDUsure(TypeBareme type) {
		ValeurDeTest zero = new ValeurDeTest(type, BigDecimal.ZERO, T4, FIN_T4);
		if (type.name().startsWith("USURE_")) {
			assertThatThrownBy(() -> baremes.ajouterValeurDeTest(zero)).isInstanceOf(DemandeRefusee.class)
					.hasMessage("Saisissez un taux d'usure entre 0,01 et 100 %, à deux décimales au plus.");
			verify(valeurs, never()).save(any());
			baremes.ajouterValeurDeTest(new ValeurDeTest(type, new BigDecimal("0.01"), T4, FIN_T4));
		} else {
			assertThat(baremes.ajouterValeurDeTest(zero).valeur()).isZero();
		}
	}

	@Test
	@DisplayName("Preprod et prod : une valeur de test présente en base est ignorée, tout changement est refusé")
	void production() {
		deTest("4.00", LocalDate.of(2026, 12, 1), MARS);
		Baremes production = new Baremes(valeurs, dateMetier, journal, alertes, false);

		assertThat(production.exiger(List.of(USURE)).get(USURE)).isEqualByComparingTo("5.40");
		assertThatThrownBy(production::revenirAuxValeursOfficielles).hasMessageContaining("ne peuvent pas être modifiés");
		ValeurDeTest saisie = new ValeurDeTest(USURE, BigDecimal.ONE, T4, FIN_T4);
		assertThatThrownBy(() -> production.ajouterValeurDeTest(saisie))
				.hasMessageContaining("ne peuvent pas être modifiés");
	}

}
