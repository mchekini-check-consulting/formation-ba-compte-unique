package com.example.bouchonsidentite.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

// PO, 13/12/2026 : exception des cartes nationales d'identité françaises prolongées de 5 ans, appliquée aussi par le
// bouchon de la pièce (décision « partout », écart à CU-7 validé).
class ValiditePieceTest {

	private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 13);
	private static final LocalDate MAJEURE = LocalDate.of(1980, 1, 1);
	private static final SaisieIdentite CNI_FRANCAISE = saisie("CARTE_NATIONALE_IDENTITE", "FRANCE");

	private static SaisieIdentite saisie(String type, String nationalite) {
		return new SaisieIdentite("Durand", "Sophie", MAJEURE, null, type, nationalite);
	}

	private static DonneesExtraites piece(LocalDate expiration) {
		return new DonneesExtraites("Durand", "Sophie", MAJEURE, expiration);
	}

	@ParameterizedTest
	@CsvSource({ "2014-01-01,false", "2014-01-02,true", "2023-12-31,true", "2024-01-01,false" })
	void bornesDeLaDateImprimee(LocalDate imprimee, boolean prolongee) {
		assertEquals(prolongee, ValiditePiece.carteProlongee(imprimee, MAJEURE, CNI_FRANCAISE));
	}

	@Test
	void seulementUneCarteFrancaiseDelivreeAUneMajeure() {
		LocalDate imprimee = LocalDate.of(2022, 6, 30);
		assertFalse(ValiditePiece.carteProlongee(imprimee, MAJEURE, saisie("TITRE_SEJOUR", "FRANCE")));
		assertFalse(ValiditePiece.carteProlongee(imprimee, MAJEURE, saisie("CARTE_NATIONALE_IDENTITE", "HORS_UE")));
		assertFalse(ValiditePiece.carteProlongee(imprimee, MAJEURE, new SaisieIdentite("D", "S", MAJEURE, null)));
		assertFalse(ValiditePiece.carteProlongee(imprimee, null, CNI_FRANCAISE));
		assertTrue(ValiditePiece.carteProlongee(imprimee, LocalDate.of(1994, 6, 30), CNI_FRANCAISE));
		assertFalse(ValiditePiece.carteProlongee(imprimee, LocalDate.of(1994, 7, 1), CNI_FRANCAISE));
	}

	@Test
	void expireeApresLeDernierJourDeValidite() {
		assertFalse(ValiditePiece.expiree(piece(AUJOURDHUI), saisie("TITRE_SEJOUR", "HORS_UE"), AUJOURDHUI));
		assertTrue(ValiditePiece.expiree(piece(AUJOURDHUI.minusDays(1)), saisie("TITRE_SEJOUR", "HORS_UE"), AUJOURDHUI));
		assertFalse(ValiditePiece.expiree(piece(LocalDate.of(2021, 12, 13)), CNI_FRANCAISE, AUJOURDHUI));
		assertTrue(ValiditePiece.expiree(piece(LocalDate.of(2021, 12, 12)), CNI_FRANCAISE, AUJOURDHUI));
	}

}
