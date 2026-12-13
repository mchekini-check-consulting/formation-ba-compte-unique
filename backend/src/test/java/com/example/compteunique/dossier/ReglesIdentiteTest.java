package com.example.compteunique.dossier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.TypePiece;

// Corrections du parcours d'ouverture (PO, 13/12/2026) : un cas par règle et par limite.
class ReglesIdentiteTest {

	private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 13);
	private static final LocalDate MAJEURE = LocalDate.of(1980, 1, 1);
	private static final TypePiece CNI = TypePiece.CARTE_NATIONALE_IDENTITE;

	@ParameterizedTest
	@CsvSource({
			"01000,France,true", "98999,France,true", "75001,France,true", "' 69003 ',France,true",
			"00000,France,false", "00999,France,false", "99000,France,false", "6900,France,false",
			"6900A,France,false", "690033,France,false",
			"1000,Belgique,true", "9999,Belgique,true", "0999,Belgique,false", "10000,Belgique,false",
			"SW1A 1AA,Autre pays,true", "10-100,Autre pays,true", "123,Autre pays,true",
			"12,Autre pays,false", "12345678901,Autre pays,false", "000,Autre pays,false", "0 0-0,Autre pays,false",
			"75_001,Autre pays,false" })
	void codePostalSelonLePays(String codePostal, String pays, boolean valide) {
		assertEquals(valide, ReglesIdentite.codePostalValide(codePostal, pays));
	}

	@Test
	void codePostalAbsentInvalide() {
		assertFalse(ReglesIdentite.codePostalValide(null, "France"));
	}

	@Test
	void dateDeNaissanceBornee() {
		assertNull(ReglesIdentite.erreurNaissance(LocalDate.of(2008, 12, 13), AUJOURDHUI));
		assertEquals(ReglesIdentite.MINEURE, ReglesIdentite.erreurNaissance(LocalDate.of(2008, 12, 14), AUJOURDHUI));
		assertEquals(ReglesIdentite.NAISSANCE_INVALIDE,
				ReglesIdentite.erreurNaissance(LocalDate.of(2026, 12, 14), AUJOURDHUI));
		assertNull(ReglesIdentite.erreurNaissance(LocalDate.of(1906, 12, 13), AUJOURDHUI));
		assertEquals(ReglesIdentite.NAISSANCE_INVALIDE,
				ReglesIdentite.erreurNaissance(LocalDate.of(1906, 12, 12), AUJOURDHUI));
	}

	@ParameterizedTest
	@CsvSource({ "2014-01-01,false", "2014-01-02,true", "2023-12-31,true", "2024-01-01,false" })
	void carteProlongeeSelonSaDateImprimee(LocalDate imprimee, boolean prolongee) {
		assertEquals(prolongee, ReglesIdentite.carteProlongee(imprimee, CNI, Nationalite.FRANCE, MAJEURE));
	}

	@Test
	void carteProlongeeSeulementPourUneCarteFrancaiseDelivreeAUneMajeure() {
		LocalDate imprimee = LocalDate.of(2022, 6, 30);
		assertFalse(ReglesIdentite.carteProlongee(imprimee, TypePiece.TITRE_SEJOUR, Nationalite.FRANCE, MAJEURE));
		assertFalse(ReglesIdentite.carteProlongee(imprimee, CNI, Nationalite.UE_HORS_FRANCE, MAJEURE));
		assertFalse(ReglesIdentite.carteProlongee(imprimee, CNI, Nationalite.FRANCE, null));
		// Délivrée le 30/06/2012 : majeure si née au plus tard le 30/06/1994.
		assertTrue(ReglesIdentite.carteProlongee(imprimee, CNI, Nationalite.FRANCE, LocalDate.of(1994, 6, 30)));
		assertFalse(ReglesIdentite.carteProlongee(imprimee, CNI, Nationalite.FRANCE, LocalDate.of(1994, 7, 1)));
	}

	@Test
	void pieceValableJusquASonDernierJourDeValidite() {
		assertTrue(ReglesIdentite.pieceValide(AUJOURDHUI, CNI, Nationalite.FRANCE, MAJEURE, AUJOURDHUI));
		assertFalse(ReglesIdentite.pieceValide(AUJOURDHUI.minusDays(1), TypePiece.TITRE_SEJOUR, Nationalite.HORS_UE,
				MAJEURE, AUJOURDHUI));
		// Carte prolongée : imprimée + 5 ans. 13/12/2021 -> 13/12/2026 (dernier jour) ; 12/12/2021 -> expirée.
		assertTrue(ReglesIdentite.pieceValide(LocalDate.of(2021, 12, 13), CNI, Nationalite.FRANCE, MAJEURE, AUJOURDHUI));
		assertFalse(
				ReglesIdentite.pieceValide(LocalDate.of(2021, 12, 12), CNI, Nationalite.FRANCE, MAJEURE, AUJOURDHUI));
		assertEquals(LocalDate.of(2028, 3, 1),
				ReglesIdentite.finDeValidite(LocalDate.of(2023, 3, 1), CNI, Nationalite.FRANCE, MAJEURE));
	}

}
