package com.example.compteunique.simulateurav;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.simulateurav.CalculAssuranceVie.Entree;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Frequence;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Projection;

// CU-548 (AV-18) : moteur de projection, exemples de la story.
class CalculAssuranceVieTest {

	private static final double PS = 0.172;

	@Test
	@DisplayName("Scénario 1 : 10 000 € + 100 €/mois pendant 8 ans → 19 600 € de versements cumulés")
	void versementsProgrammesMensuels() {
		Projection p = CalculAssuranceVie
				.projeter(new Entree(10_000, 100, Frequence.MENSUELLE, 8, 0.5, 0.029, 0.04, 0.0065, 0.0085, 0, PS));

		assertThat(p.verse()).isCloseTo(19_600, within(1e-6));
		assertThat(p.annees()).hasSize(8);
		assertThat(p.annees().getFirst().verse()).isCloseTo(11_200, within(1e-6));
		assertThat(p.capital()).isGreaterThan(p.verse());
	}

	@Test
	@DisplayName("Trimestriel : 4 versements par an ; aucun : seul le versement initial")
	void frequences() {
		assertThat(CalculAssuranceVie.projeter(new Entree(1_000, 300, Frequence.TRIMESTRIELLE, 2, 0, 0, 0, 0, 0, 0, PS))
				.verse()).isCloseTo(3_400, within(1e-6));
		assertThat(CalculAssuranceVie.projeter(new Entree(1_000, 300, Frequence.AUCUNE, 2, 0, 0, 0, 0, 0, 0, PS)).verse())
				.isCloseTo(1_000, within(1e-6));
	}

	@Test
	@DisplayName("Scénario 2 : 10 000 € en unités de compte, 4 %, frais 0,65 %, 10 ans → 13 868 €, frais 934 €")
	void fraisComposes() {
		Entree e = new Entree(10_000, 0, Frequence.AUCUNE, 10, 0, 0.029, 0.04, 0.0065, 0.0065, 0, PS);

		double capital = CalculAssuranceVie.projeter(e).capital();
		double sansFrais = CalculAssuranceVie.projeter(e.sansFrais()).capital();

		assertThat(Math.round(capital)).isEqualTo(13_868);
		assertThat(Math.round(sansFrais - capital)).isEqualTo(934);
	}

	@Test
	@DisplayName("Une année pleine : (1 + rendement) × (1 − frais)")
	void anneePleine() {
		double capital = CalculAssuranceVie
				.projeter(new Entree(10_000, 0, Frequence.AUCUNE, 1, 0, 0, 0.04, 0, 0.01, 0, PS)).capital();

		assertThat(capital).isCloseTo(10_000 * 1.04 * 0.99, within(1e-6));
	}

	@Test
	@DisplayName("Fonds en euros : 17,2 % de prélèvements sociaux retirés des intérêts à chaque fin d'année")
	void prelevementsSociauxAnnuels() {
		Projection p = CalculAssuranceVie
				.projeter(new Entree(10_000, 0, Frequence.AUCUNE, 2, 1, 0.029, 0, 0, 0, 0, PS));

		double premiereAnnee = 10_000 + 290 * (1 - PS);
		assertThat(p.annees().getFirst().capital()).isCloseTo(premiereAnnee, within(1e-6));
		assertThat(p.capitalFondsEuros()).isCloseTo(premiereAnnee * (1 + 0.029 * (1 - PS)), within(1e-6));
		assertThat(p.capitalUc()).isZero();
		assertThat(p.gainsUc()).isZero();
	}

	@Test
	@DisplayName("Pas de prélèvements sociaux sans intérêts (frais supérieurs au rendement)")
	void sansInterets() {
		Projection p = CalculAssuranceVie.projeter(new Entree(10_000, 0, Frequence.AUCUNE, 1, 1, 0, 0, 0.01, 0, 0, PS));

		assertThat(p.capital()).isCloseTo(9_900, within(1e-6));
		assertThat(p.gainsFondsEuros()).isCloseTo(-100, within(1e-6));
	}

	@Test
	@DisplayName("CU-708 : 10 000 € et 3 % de frais sur versement → 9 700 € investis, 10 000 € versés")
	void fraisSurVersementInitial() {
		Projection p = CalculAssuranceVie.projeter(new Entree(10_000, 0, Frequence.AUCUNE, 1, 0.5, 0, 0, 0, 0, 0.03, PS));

		assertThat(p.verse()).isCloseTo(10_000, within(1e-6));
		assertThat(p.investi()).isCloseTo(9_700, within(1e-6));
		assertThat(p.capital()).as("rendement nul : aucun prélèvement, aucune perte").isCloseTo(9_700, within(1e-6));
	}

	@Test
	@DisplayName("CU-708 : frais sur versement retirés aussi des versements mensuels et trimestriels")
	void fraisSurVersementsProgrammes() {
		assertThat(CalculAssuranceVie.projeter(new Entree(1_000, 100, Frequence.MENSUELLE, 1, 0.5, 0, 0, 0, 0, 0.03, PS))
				.investi()).isCloseTo(2_200 * 0.97, within(1e-6));
		assertThat(CalculAssuranceVie
				.projeter(new Entree(1_000, 300, Frequence.TRIMESTRIELLE, 1, 0.5, 0, 0, 0, 0, 0.03, PS)).investi())
				.isCloseTo(2_200 * 0.97, within(1e-6));
	}

	@Test
	@DisplayName("CU-708 : intérêts du fonds en euros calculés sur le montant investi")
	void interetsSurLeMontantInvesti() {
		Projection p = CalculAssuranceVie.projeter(new Entree(10_000, 0, Frequence.AUCUNE, 1, 1, 0.02, 0, 0, 0, 0.03, PS));

		assertThat(p.gainsFondsEuros()).isCloseTo(9_700 * 0.02 * (1 - PS), within(1e-6));
	}

}
