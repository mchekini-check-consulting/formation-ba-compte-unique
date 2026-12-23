package com.example.compteunique.clausedeces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.dossier.Dossier;

// CU-343 / CU-620, règle 10 et précision 3 : contrôles et comparaison d'une clause.
class ClauseTest {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 23);
	private static final LocalDate NAISSANCE = LocalDate.of(1980, 11, 28);

	private static Beneficiaire b(String nom, String prenom, String naissance, String part) {
		return new Beneficiaire(nom, prenom, naissance == null ? null : LocalDate.parse(naissance),
				part == null ? null : new BigDecimal(part));
	}

	private static Clause valider(Beneficiaire... personnes) {
		Dossier titulaire = mock(Dossier.class);
		when(titulaire.getNomNaissance()).thenReturn("Lefèvre");
		when(titulaire.getNomUsage()).thenReturn("Le Goff");
		when(titulaire.getPrenoms()).thenReturn("Hélène Marie");
		when(titulaire.getDateNaissance()).thenReturn(NAISSANCE);
		return Clause.valider(TypeClause.NOMMEE, List.of(personnes), titulaire, JOUR);
	}

	private static void refus(String message, Beneficiaire... personnes) {
		assertThatThrownBy(() -> valider(personnes)).hasMessage(message);
	}

	@Test
	@DisplayName("Les trois choix ; sans choix : refus ; chaque refus a son motif de log")
	void choix() {
		assertThat(Clause.valider(TypeClause.AUCUN, null, null, JOUR)).isEqualTo(Clause.AUCUNE);
		Clause standard = Clause.valider(TypeClause.STANDARD, null, null, JOUR);
		assertThat(ClauseStandard.texte(standard.versionTexte()))
				.isEqualTo("mon conjoint ou partenaire de Pacs, à défaut mes enfants, à défaut mes héritiers");
		assertThat(ClauseStandard.texte(null)).isNull();
		assertThatThrownBy(() -> Clause.valider(null, null, null, JOUR)).hasMessage(Clause.TYPE_REQUIS);
		assertThat(Clause.MOTIFS).containsKeys(Clause.TYPE_REQUIS, Clause.ELLE_MEME, Clause.EN_DOUBLE);
	}

	@Test
	@DisplayName("Ligne incomplète, quote-part hors limites, plus de 10 personnes, total différent de 100 % : refus")
	void lignes() {
		refus(Clause.BENEFICIAIRE_INCOMPLET);
		refus(Clause.BENEFICIAIRE_INCOMPLET, b(" ", "Léa", "2010-05-01", "100"));
		refus(Clause.BENEFICIAIRE_INCOMPLET, b("Martin", "-", "2010-05-01", "100"));
		refus(Clause.BENEFICIAIRE_INCOMPLET, b("Martin", "Léa", null, "100"));
		refus(Clause.BENEFICIAIRE_INCOMPLET, b("Martin", "Léa", "2010-05-01", null));
		refus(Clause.BENEFICIAIRE_INCOMPLET, b("Martin", "Léa", "2010-05-01", "33.333"));
		refus(Clause.BENEFICIAIRE_INCOMPLET, b("M".repeat(71), "Léa", "2010-05-01", "100"));
		Beneficiaire[] onze = new Beneficiaire[11];
		java.util.Arrays.fill(onze, b("Martin", "Léa", "2010-05-01", "1"));
		refus(Clause.TROP_DE_BENEFICIAIRES, onze);
		refus(Clause.QUOTES_PARTS, b("Martin", "Léa", "2010-05-01", "60"), b("Martin", "Hugo", "2012-03-09", "30"));
		assertThat(valider(b(" Martin ", "Léa", "2010-05-01", "33.34"), b("Martin", "Hugo", "2012-03-09", "66.66"))
				.beneficiaires().getFirst().nom()).isEqualTo("Martin");
	}

	@Test
	@DisplayName("Date de naissance future refusée ; née aujourd'hui acceptée")
	void naissance() {
		refus(Clause.NAISSANCE_FUTURE, b("Martin", "Léa", "2026-12-24", "100"));
		assertThat(valider(b("Martin", "Léa", "2026-12-23", "100")).beneficiaires()).hasSize(1);
	}

	@Test
	@DisplayName("Précision 3 : personne en double, sans tenir compte des accents, majuscules et espaces")
	void enDouble() {
		refus(Clause.EN_DOUBLE, b("Le Fèvre", "Léa", "2010-05-01", "50"), b("LEFEVRE", "lea", "2010-05-01", "50"));
		assertThat(valider(b("Martin", "Léa", "2010-05-01", "50"), b("Martin", "Léa", "2011-05-01", "50"))
				.beneficiaires()).hasSize(2);
	}

	@Test
	@DisplayName("La cliente ne peut pas se désigner : nom de naissance ou d'usage, tous ses prénoms ou le premier ; une "
			+ "homonyme née un autre jour est acceptée")
	void elleMeme() {
		refus(Clause.ELLE_MEME, b("LEFEVRE", "helene", "1980-11-28", "100"));
		refus(Clause.ELLE_MEME, b("Le Goff", "Hélène Marie", "1980-11-28", "100"));
		assertThat(valider(b("Lefèvre", "Hélène", "2010-11-28", "100")).beneficiaires()).hasSize(1);
		assertThat(valider(b("Lefèvre", "Paul", "1980-11-28", "100")).beneficiaires()).hasSize(1);
	}

	@Test
	@DisplayName("Précision 3 : même clause sans tenir compte des accents, majuscules, espaces ni de l'ordre ; une autre part, "
			+ "un autre type ou un autre texte standard : clause différente")
	void comparaison() {
		Clause clause = valider(b("Le Fèvre", "Léa", "2010-05-01", "60"), b("Martin", "Hugo", "2012-03-09", "40"));
		assertThat(clause.memeQue(valider(b("martin", "HUGO", "2012-03-09", "40.0"),
				b("LEFEVRE", "Lea", "2010-05-01", "60")))).isTrue();
		assertThat(clause.memeQue(valider(b("Le Fèvre", "Léa", "2010-05-01", "50"),
				b("Martin", "Hugo", "2012-03-09", "50")))).isFalse();
		assertThat(clause.memeQue(Clause.AUCUNE)).isFalse();
		assertThat(new Clause(TypeClause.STANDARD, "1", List.of())
				.memeQue(new Clause(TypeClause.STANDARD, "2", List.of()))).isFalse();
	}

}
