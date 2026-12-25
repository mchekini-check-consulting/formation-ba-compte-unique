package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.credit.CreditsCliente.StatutCredit;
import com.example.compteunique.patrimoine.CalculPatrimoine.Part;
import com.example.compteunique.patrimoine.CalculPatrimoine.Totaux;

// CU-358 (patrimoine net) et CU-364 (répartition) : scénarios Gherkin, sur des montants en euros.
class CalculPatrimoineTest {

	private static BigDecimal e(long euros) {
		return BigDecimal.valueOf(euros);
	}

	private static Rubrique rubrique(Categorie c, Produit... produits) {
		return new Rubrique(c, true, List.of(produits));
	}

	private static Produit compte(long euros) {
		return Produit.simple(TypeProduit.COMPTE_COURANT, "1", "FR76 •••• 0001", e(euros));
	}

	private static Produit livret(long euros) {
		return Produit.simple(TypeProduit.LIVRET_A, "LA-1", "LA-1", e(euros));
	}

	private static Produit per(long euros, Long enCours) {
		return new Produit(TypeProduit.PER, "PER-1", "PER-1", e(euros), null, enCours == null ? null : e(enCours),
				null, null, null, null, null);
	}

	private static Produit credit(StatutCredit statut, long euros) {
		return new Produit(TypeProduit.CREDIT, "7", "7", e(euros), null, null, statut.name(), null, null, null, null);
	}

	private static List<Rubrique> patrimoine(long compte, long livret, long per, Produit... credits) {
		List<Rubrique> r = new ArrayList<>();
		r.add(rubrique(Categorie.COMPTE_COURANT, compte(compte)));
		r.add(livret == 0 ? rubrique(Categorie.EPARGNE) : rubrique(Categorie.EPARGNE, livret(livret)));
		r.add(per == 0 ? rubrique(Categorie.PLACEMENTS) : rubrique(Categorie.PLACEMENTS, per(per, null)));
		r.add(rubrique(Categorie.CREDITS, credits));
		return r;
	}

	@Test
	@DisplayName("CU-358 sc. 1 : 12 000 € d'avoirs, 4 000 € restant dû → net 8 000 €")
	void avecCredit() {
		Totaux t = CalculPatrimoine.totaux(patrimoine(6_000, 4_000, 2_000, credit(StatutCredit.FONDS_VERSES, 4_000)));

		assertThat(t.avoirs()).isEqualByComparingTo("12000");
		assertThat(t.dettes()).isEqualByComparingTo("4000");
		assertThat(t.net()).isEqualByComparingTo("8000");
	}

	@Test
	@DisplayName("CU-358 sc. 2 : sans crédit, dettes à 0 €")
	void sansCredit() {
		assertThat(CalculPatrimoine.totaux(patrimoine(6_000, 0, 0)).dettes()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("CU-358 sc. 3 : 3 000 € de fonds versés sur le compte courant → avoirs et dettes +3 000 €, net inchangé")
	void versementDesFonds() {
		Totaux avant = CalculPatrimoine
				.totaux(patrimoine(6_000, 4_000, 2_000, credit(StatutCredit.FONDS_VERSES, 4_000)));
		Totaux apres = CalculPatrimoine.totaux(patrimoine(9_000, 4_000, 2_000,
				credit(StatutCredit.FONDS_VERSES, 4_000), credit(StatutCredit.FONDS_VERSES, 3_000)));

		assertThat(apres.avoirs()).isEqualByComparingTo(avant.avoirs().add(e(3_000)));
		assertThat(apres.dettes()).isEqualByComparingTo(avant.dettes().add(e(3_000)));
		assertThat(apres.net()).isEqualByComparingTo("8000").isEqualByComparingTo(avant.net());
	}

	@Test
	@DisplayName("CU-358 sc. 4 / CU-356 sc. 3 : 100 € versés du compte vers le PER, pas encore exécutés → avoirs inchangés")
	void versementEnCours() {
		List<Rubrique> avant = patrimoine(6_000, 4_000, 2_000);
		List<Rubrique> apres = List.of(rubrique(Categorie.COMPTE_COURANT, compte(5_900)),
				rubrique(Categorie.EPARGNE, livret(4_000)), rubrique(Categorie.PLACEMENTS, per(2_000, 100L)),
				rubrique(Categorie.CREDITS));

		assertThat(CalculPatrimoine.totaux(apres).avoirs()).isEqualByComparingTo("12000")
				.isEqualByComparingTo(CalculPatrimoine.totaux(avant).avoirs());
		assertThat(CalculPatrimoine.montant(apres.get(2))).isEqualByComparingTo("2100");
	}

	@Test
	@DisplayName("CU-358 sc. 5 : crédit signé de 3 000 €, fonds pas versés → pas dans les dettes")
	void creditEnAttenteDesFonds() {
		Totaux t = CalculPatrimoine.totaux(patrimoine(6_000, 0, 0, credit(StatutCredit.EN_ATTENTE_DES_FONDS, 3_000)));

		assertThat(t.dettes()).isEqualByComparingTo("0");
		assertThat(t.net()).isEqualByComparingTo("6000");
	}

	@Test
	@DisplayName("CU-358 règle 3 : patrimoine net négatif possible")
	void netNegatif() {
		assertThat(CalculPatrimoine.totaux(patrimoine(1_000, 0, 0, credit(StatutCredit.FONDS_VERSES, 3_000))).net())
				.isEqualByComparingTo("-2000");
	}

	@Test
	@DisplayName("CU-358 sc. 6 / CU-364 règle 6 : une rubrique indisponible → ni totaux ni répartition")
	void sourceIndisponible() {
		List<Rubrique> r = new ArrayList<>(patrimoine(6_000, 4_000, 0));
		r.set(2, new Rubrique(Categorie.PLACEMENTS, false, List.of()));

		assertThat(CalculPatrimoine.totaux(r)).isNull();
		assertThat(CalculPatrimoine.repartition(r)).isEmpty();
	}

	@Test
	@DisplayName("CU-364 sc. 1 : 6 000 / 4 000 / 2 000 € → 50 / 33 / 17 %")
	void repartition() {
		assertThat(CalculPatrimoine.repartition(patrimoine(6_000, 4_000, 2_000))).extracting(Part::pourcentage)
				.containsExactly(50, 33, 17);
	}

	@Test
	@DisplayName("CU-364 sc. 2 : sans Livret A, la catégorie épargne n'apparaît pas")
	void categorieVide() {
		assertThat(CalculPatrimoine.repartition(patrimoine(6_000, 0, 2_000))).extracting(Part::categorie)
				.containsExactly(Categorie.COMPTE_COURANT, Categorie.PLACEMENTS);
	}

	@Test
	@DisplayName("CU-364 sc. 3 : un crédit en cours n'entre pas dans les pourcentages")
	void creditExclu() {
		assertThat(CalculPatrimoine.repartition(patrimoine(6_000, 4_000, 2_000,
				credit(StatutCredit.FONDS_VERSES, 50_000)))).extracting(Part::pourcentage).containsExactly(50, 33, 17);
	}

	@Test
	@DisplayName("CU-364 sc. 4 : 3 × 1 000 € → somme des pourcentages = 100 %, l'écart à la plus grande catégorie")
	void sommeA100() {
		List<Part> parts = CalculPatrimoine.repartition(patrimoine(1_000, 1_000, 1_000));

		assertThat(parts.stream().mapToInt(Part::pourcentage).sum()).isEqualTo(100);
		assertThat(parts).extracting(Part::pourcentage).containsExactly(34, 33, 33);
	}

	@Test
	@DisplayName("CU-364 : 12,5 / 12,5 / 75 % arrondis à 101 % → la plus grande catégorie rend 1 point")
	void ecartNegatif() {
		assertThat(CalculPatrimoine.repartition(patrimoine(1_250, 1_250, 7_500))).extracting(Part::pourcentage)
				.containsExactly(13, 13, 74);
	}

	@Test
	@DisplayName("CU-364 : aucun avoir → pas de répartition")
	void aucunAvoir() {
		assertThat(CalculPatrimoine.repartition(patrimoine(0, 0, 0))).isEmpty();
	}

}
