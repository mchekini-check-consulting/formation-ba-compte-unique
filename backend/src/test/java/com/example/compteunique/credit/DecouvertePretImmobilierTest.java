package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.credit.DecouvertePretImmobilier.Contenu;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-599 : textes et exemple de « Découvrir le prêt immobilier ».
class DecouvertePretImmobilierTest {

	private final Baremes baremes = mock(Baremes.class);
	private final SimulateurImmobilier simulateur = mock(SimulateurImmobilier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final DecouvertePretImmobilier decouverte = new DecouvertePretImmobilier(baremes, simulateur, fonctionnalites,
			dateMetier);

	/** Taux de 20 ans : le reste vient des mêmes barèmes que le simulateur. */
	private void baremes(String tauxPct) {
		when(baremes.trouver(PretImmobilier.TYPES, "Simulateur indisponible")).thenReturn(Optional.of(Map.of(
				TypeBareme.TAUX_IMMO_15_A_20_ANS, new BigDecimal(tauxPct), TypeBareme.USURE_IMMO_20_ANS_ET_PLUS,
				new BigDecimal("5.40"), TypeBareme.ASSURANCE_IMMO, new BigDecimal("0.30"), TypeBareme.FRAIS_DOSSIER_IMMO,
				new BigDecimal("1000"), TypeBareme.GARANTIE_IMMO, new BigDecimal("1.33"))));
	}

	private static String tout(Contenu c) {
		return Stream.concat(c.parties().stream().flatMap(p -> Stream.concat(p.paragraphes().stream(), p.etapes().stream())),
				c.informations().stream().flatMap(i -> i.paragraphes().stream())).collect(Collectors.joining("\n"));
	}

	@Test
	@DisplayName("Exemple de 200 000 € sur 20 ans calculé avec les barèmes du jour ; il suit un changement de taux")
	void exemple() {
		baremes("3.80");
		Contenu c = decouverte.contenu();
		assertThat(c.exemple().mensualite()).isEqualByComparingTo("1240.99");
		assertThat(c.exemple().taegPct()).isEqualByComparingTo("4.58");
		assertThat(c.exemple().totalDu()).isEqualByComparingTo("301497.60");
		assertThat(c.exempleIndisponible()).isNull();
		assertThat(c.informations().get(5).paragraphes().getFirst()).contains("101 497,60 €", "301 497,60 €", "4,58 %");
		assertThat(c.informations().get(7).paragraphes()).contains("Dans l'exemple : 240 mensualités de 1 240,99 €.");

		baremes("4.00");
		assertThat(decouverte.contenu().exemple().mensualite()).isGreaterThan(new BigDecimal("1240.99"));
	}

	@Test
	@DisplayName("Barème périmé : aucun montant, « momentanément indisponible » sur la page et dans les informations du PDF")
	void exempleIndisponible() {
		when(baremes.trouver(PretImmobilier.TYPES, "Simulateur indisponible")).thenReturn(Optional.empty());
		Contenu c = decouverte.contenu();
		assertThat(c.exemple()).isNull();
		assertThat(c.exempleIndisponible()).isEqualTo("L'exemple chiffré est momentanément indisponible.");
		assertThat(c.informations().get(5).paragraphes()).containsExactly("L'exemple chiffré est momentanément indisponible.");
		assertThat(tout(c)).doesNotContain("1 240,99", "4,58");
	}

	@Test
	@DisplayName("12 points de l'article R313-3, étapes, délais et formulations validées ; jamais « accordé » ni « garanti »")
	void textes() {
		baremes("3.80");
		Contenu c = decouverte.contenu();
		assertThat(c.informations()).hasSize(12);
		for (int i = 0; i < 12; i++) {
			assertThat(c.informations().get(i).titre()).startsWith((i + 1) + ". ");
			assertThat(c.informations().get(i).paragraphes()).isNotEmpty();
		}
		assertThat(c.parties().get(1).etapes()).hasSize(9);
		assertThat(tout(c)).contains("Hi-Tech Bank", "au moins 30 jours", "10 jours de réflexion", "dans les 4 mois",
				"Si le prêt vous est refusé, vous pouvez renoncer à l'achat et récupérer la somme versée.",
				"L'indemnité est limitée au plus petit de ces deux montants : 6 mois d'intérêts sur la somme remboursée, ou 3 % "
						+ "du capital restant dû.")
				.doesNotContain("Banque Compte unique");
		assertThat(tout(c).toLowerCase(Locale.FRENCH)).doesNotContainPattern("accordée?s?\\b|\\bgarantie?s? à |prêt garanti");
		for (String garantie : c.informations().get(3).paragraphes()) {
			assertThat(garantie).contains("Nature juridique :", "Bénéficiaire :", "Fonctionnement :", "Effets :");
		}
		assertThat(c.engagement()).startsWith("Un crédit vous engage et doit être remboursé.");
		assertThat(c.version()).isNotBlank();
	}

	@Test
	@DisplayName("« Texte provisoire » affiché en local, dev et qualif seulement")
	void avertissement() {
		baremes("3.80");
		assertThat(decouverte.contenu().avertissement()).isNull();
		when(fonctionnalites.etats()).thenReturn(Map.of("outils-test", true));
		assertThat(decouverte.contenu().avertissement()).isEqualTo("Texte provisoire, à valider par la conformité");
	}

	@Test
	@DisplayName("Dates : celle de la version, et la date métier (même simulée) pour la création du document")
	void dates() {
		baremes("3.80");
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2027, 2, 3));
		assertThat(decouverte.contenu().versionDu()).isEqualTo(LocalDate.of(2026, 12, 24));
		assertThat(decouverte.contenu().creeLe()).isEqualTo(LocalDate.of(2027, 2, 3));
	}

	@Test
	@DisplayName("Interrupteur désactivé : refus, aucun barème lu")
	void interrupteur() {
		doThrow(new DemandeRefusee(HttpStatus.CONFLICT, "Bientôt disponible")).when(simulateur).exigerActive();
		assertThatThrownBy(decouverte::contenu).isInstanceOf(DemandeRefusee.class);
		verifyNoInteractions(baremes);
	}

}
