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
