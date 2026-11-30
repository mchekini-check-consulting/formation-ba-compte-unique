package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.catalogue.SupportsEligibles.SupportEligible;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.Allocation.Ligne;
import com.example.compteunique.gestion.Allocation.Montant;

// CU-314 / CU-338 : allocation cible de la gestion pilotée et répartition d'un versement.
class AllocationTest {

	static SupportEligible support(String isin, int risque, boolean nonCote) {
		return new SupportEligible(isin, "Support " + isin, "Catégorie", risque, new BigDecimal("0.50"),
				BigDecimal.TEN, LocalDate.of(2026, 11, 25), nonCote, null, null);
	}

	static final List<SupportEligible> CATALOGUE = List.of(support("MONETAIRE", 1, false),
			support("OBLIG", 3, false), support("ACTIONS", 5, false), support("MONDE", 6, false),
			support("NONCOTE", 6, true));

	private static BigDecimal total(List<Ligne> lignes, java.util.function.Predicate<Ligne> filtre) {
		return lignes.stream().filter(filtre).map(Ligne::partPct).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private static BigDecimal montant(List<Montant> montants, String isin) {
		return montants.stream().filter(m -> m.codeIsin().equals(isin)).map(Montant::montant)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	@Test
	@DisplayName("PER dynamique à 15 ans (grille : 10 % faible risque, 8 % non coté) : l'allocation respecte les deux "
			+ "parts minimales et totalise 100 %")
	void respecteLesPartsMinimales() {
		List<Ligne> lignes = Allocation.calculer(CATALOGUE, new BigDecimal("8"), new BigDecimal("10")).lignes();

		assertThat(total(lignes, l -> true)).isEqualByComparingTo("100");
		assertThat(total(lignes, Ligne::nonCote)).isEqualByComparingTo("8");
		assertThat(total(lignes, l -> !l.nonCote() && l.niveauRisque() <= 3)).isEqualByComparingTo("10");
		assertThat(lignes).extracting(Ligne::codeIsin).containsExactly("NONCOTE", "MONETAIRE", "OBLIG", "ACTIONS",
				"MONDE");
		assertThat(lignes).extracting(Ligne::partPct).containsExactly(new BigDecimal("8.00"), new BigDecimal("5.00"),
				new BigDecimal("5.00"), new BigDecimal("41.00"), new BigDecimal("41.00"));
	}

	@Test
	@DisplayName("AV dynamique : sur un versement de 1 000 €, au moins 80 € vont sur des supports non cotés")
	void versementAvecQuotaDeNonCote() {
		List<Montant> montants = Allocation.calculer(CATALOGUE, new BigDecimal("8"), BigDecimal.ZERO)
				.repartir(new BigDecimal("1000.00"));

		assertThat(montant(montants, "NONCOTE")).isGreaterThanOrEqualTo(new BigDecimal("80.00"));
		assertThat(montants.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("1000.00");
	}

	@Test
	@DisplayName("Arrondis : la part minimale est arrondie au centime supérieur, le total reste exact")
	void arrondis() {
		List<SupportEligible> supports = List.of(support("NC1", 6, true), support("NC2", 6, true),
				support("NC3", 6, true), support("A", 5, false));
		List<Montant> montants = Allocation.calculer(supports, new BigDecimal("4"), BigDecimal.ZERO)
				.repartir(new BigDecimal("33.33"));

		BigDecimal nonCote = montant(montants, "NC1").add(montant(montants, "NC2")).add(montant(montants, "NC3"));
		assertThat(nonCote).isGreaterThanOrEqualTo(new BigDecimal("1.3332"));
		assertThat(montants.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("33.33");
		List<Ligne> lignes = Allocation.calculer(supports, new BigDecimal("4"), BigDecimal.ZERO).lignes();
		assertThat(lignes).extracting(Ligne::partPct).containsExactly(new BigDecimal("1.33"), new BigDecimal("1.33"),
				new BigDecimal("1.34"), new BigDecimal("96.00"));
	}

	@Test
	@DisplayName("Profil prudent sans support de niveau 4 et plus : le reste va sur les supports à faible risque")
	void resteSurLeFaibleRisque() {
		List<Ligne> lignes = Allocation.calculer(List.of(support("MONETAIRE", 1, false), support("OBLIG", 3, false)),
				BigDecimal.ZERO, new BigDecimal("90")).lignes();

		assertThat(lignes).extracting(Ligne::partPct).containsExactly(new BigDecimal("50.00"),
				new BigDecimal("50.00"));
	}

	@Test
	@DisplayName("Décision PO du 30/11/2026 : 100 € sur 3 supports → 33,34 + 33,33 + 33,33 ; le total est exactement le "
			+ "montant versé, quels que soient le montant et le nombre de supports")
	void centimesRestantsSurLaLigneLaPlusElevee() {
		List<SupportEligible> trois = List.of(support("A", 5, false), support("B", 5, false), support("C", 5, false));
		assertThat(Allocation.calculer(trois, BigDecimal.ZERO, BigDecimal.ZERO).repartir(new BigDecimal("100.00")))
				.extracting(Montant::montant).containsExactly(new BigDecimal("33.34"), new BigDecimal("33.33"),
						new BigDecimal("33.33"));
		for (String montant : List.of("0.01", "0.02", "1.00", "33.33", "50.00", "99.99", "1234.56", "100000.01")) {
			for (String fonds : List.of("0", "12.5", "40")) {
				List<Montant> lignes = Allocation.calculer(CATALOGUE, new BigDecimal("8"), new BigDecimal("10"),
						new BigDecimal(fonds)).repartir(new BigDecimal(montant));
				assertThat(lignes.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
						.as(montant + " avec " + fonds + " % de fonds en euros").isEqualByComparingTo(montant);
				assertThat(lignes).allSatisfy(l -> assertThat(l.montant()).isPositive());
			}
		}
	}

	@Test
	@DisplayName("Décision PO du 30/11/2026 : les centimes restants vont au fonds en euros s'il est dans la grille ; le quota "
			+ "de non coté reste au centime supérieur")
	void centimesRestantsSurLeFondsEnEuros() {
		List<SupportEligible> supports = List.of(support("A", 5, false), support("B", 5, false), support("C", 5, false),
				support("NC", 6, true));
		Allocation allocation = Allocation.calculer(supports, new BigDecimal("8"), BigDecimal.ZERO, new BigDecimal("42"));
		List<Montant> lignes = allocation.repartir(new BigDecimal("100.01"));

		assertThat(allocation.contientFondsEuros()).isTrue();
		assertThat(montant(lignes, "NC")).isEqualByComparingTo("8.01");
		// Fonds : 42,00 (arrondi vers le bas) ; reste 50,00 → 16,66 × 3, les 2 centimes vont au fonds en euros.
		assertThat(montant(lignes, "A")).isEqualByComparingTo("16.66");
		assertThat(montant(lignes, "FONDS_EUROS")).isEqualByComparingTo("42.02");
		assertThat(total(allocation.lignes(), l -> true)).isEqualByComparingTo("100");
		assertThat(Allocation.calculer(supports, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100"))
				.repartir(new BigDecimal("100.01"))).singleElement()
				.satisfies(l -> assertThat(l.montant()).isEqualByComparingTo("100.01"));
	}

	@Test
	@DisplayName("PO du 30/11/2026 : 1 234,56 € en profil dynamique (8 % de non coté) : 98,77 € de non coté (centime "
			+ "supérieur), les autres lignes vers le bas, total exact")
	void montantQuiNeSeDivisePasJuste() {
		List<SupportEligible> supports = List.of(support("NC1", 6, true), support("NC2", 6, true), support("A", 5, false),
				support("B", 5, false), support("C", 5, false));
		List<Montant> lignes = Allocation.calculer(supports, new BigDecimal("8"), BigDecimal.ZERO)
				.repartir(new BigDecimal("1234.56"));

		assertThat(montant(lignes, "NC1").add(montant(lignes, "NC2"))).isEqualByComparingTo("98.77");
		// Reste 1 135,79 € : 378,59 × 3 = 1 135,77, les 2 centimes sur la ligne la plus élevée.
		assertThat(montant(lignes, "A")).isEqualByComparingTo("378.61");
		assertThat(montant(lignes, "B")).isEqualByComparingTo("378.59");
		assertThat(montant(lignes, "C")).isEqualByComparingTo("378.59");
		assertThat(lignes.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("1234.56");
	}

	@Test
	@DisplayName("PO du 30/11/2026 : le fonds en euros compte dans le minimum à faible risque du PER, en dessous, à égalité "
			+ "et au-dessus du minimum ; il n'a pas de niveau de risque")
	void fondsEnEurosDansLeMinimumFaibleRisque() {
		BigDecimal versement = new BigDecimal("1234.56");
		BigDecimal minimum = new BigDecimal("30");
		for (String part : List.of("10", "30", "50")) {
			Allocation allocation = Allocation.calculer(CATALOGUE, new BigDecimal("8"), minimum, new BigDecimal(part));
			List<Montant> lignes = allocation.repartir(versement);
			assertThat(montant(lignes, "FONDS_EUROS").add(montant(lignes, "MONETAIRE")).add(montant(lignes, "OBLIG")))
					.as(part).isGreaterThanOrEqualTo(new BigDecimal("370.37"));
			assertThat(lignes.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
					.isEqualByComparingTo(versement);
			assertThat(total(allocation.lignes(), l -> true)).isEqualByComparingTo("100");
			assertThat(total(allocation.lignes(),
					l -> l.niveauRisque() == null || !l.nonCote() && l.niveauRisque() <= 3))
					.isEqualByComparingTo(minimum.max(new BigDecimal(part)));
			assertThat(allocation.lignes()).filteredOn(l -> l.codeIsin().equals("FONDS_EUROS")).singleElement()
					.satisfies(l -> assertThat(l.niveauRisque()).isNull());
		}
		// Le fonds en euros suffit : pas besoin d'un support à faible risque.
		assertThat(Allocation.calculer(List.of(support("ACTIONS", 5, false)), BigDecimal.ZERO, minimum, minimum).lignes())
				.hasSize(2);
	}

	@Test
	@DisplayName("Parts minimales à 100 % ensemble : le versement n'est pas dépassé malgré les arrondis")
	void partsMinimalesAuMaximum() {
		List<Montant> montants = Allocation.calculer(CATALOGUE, new BigDecimal("50.5"), new BigDecimal("49.5"))
				.repartir(new BigDecimal("0.03"));

		assertThat(montants.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("0.03");
	}

	@Test
	@DisplayName("Part minimale sans support pour la recevoir : allocation refusée avec un message clair")
	void refuseeSansSupport() {
		List<SupportEligible> cotes = List.of(support("ACTIONS", 5, false));

		assertThatThrownBy(() -> Allocation.calculer(cotes, new BigDecimal("8"), BigDecimal.ZERO))
				.isInstanceOf(AllocationImpossible.class).hasMessageContaining("non coté").hasMessageContaining("8 %");
		assertThatThrownBy(() -> Allocation.calculer(cotes, BigDecimal.ZERO, new BigDecimal("10")))
				.isInstanceOf(AllocationImpossible.class).hasMessageContaining("faible risque");
		assertThatThrownBy(() -> Allocation.calculer(List.of(), BigDecimal.ZERO, BigDecimal.ZERO))
				.isInstanceOf(AllocationImpossible.class).hasMessageContaining("Aucun support");
	}

}
