package com.example.bouchonsidentite.document;

import java.time.LocalDate;

/**
 * Validité de la pièce (PO, 13/12/2026, décision « partout ») : une pièce est valide jusqu'à sa date d'expiration
 * incluse ; une carte nationale d'identité française délivrée à une majeure entre le 02/01/2004 et le 31/12/2013 (date
 * imprimée entre le 02/01/2014 et le 31/12/2023, majeure à la date imprimée moins 10 ans) reste valable 5 ans de plus.
 * Même règle que le serveur principal (dossier/ReglesIdentite) et que l'écran.
 */
final class ValiditePiece {

	static final LocalDate PROLONGATION_DEBUT = LocalDate.of(2014, 1, 2);
	static final LocalDate PROLONGATION_FIN = LocalDate.of(2023, 12, 31);
	private static final int AGE_MAJORITE = 18;
	private static final int DUREE_CARTE_ANS = 10;
	private static final int PROLONGATION_ANS = 5;
	private static final String CARTE_NATIONALE_IDENTITE = "CARTE_NATIONALE_IDENTITE";
	private static final String FRANCE = "FRANCE";

	private ValiditePiece() {
	}

	/** naissance : date de naissance lue sur la pièce. */
	static boolean carteProlongee(LocalDate imprimee, LocalDate naissance, SaisieIdentite saisie) {
		if (!CARTE_NATIONALE_IDENTITE.equals(saisie.typePiece()) || !FRANCE.equals(saisie.nationalite())
				|| naissance == null || imprimee.isBefore(PROLONGATION_DEBUT) || imprimee.isAfter(PROLONGATION_FIN)) {
			return false;
		}
		return !naissance.plusYears(AGE_MAJORITE).isAfter(imprimee.minusYears(DUREE_CARTE_ANS));
	}

	static boolean expiree(DonneesExtraites donnees, SaisieIdentite saisie, LocalDate aujourdhui) {
		LocalDate fin = carteProlongee(donnees.dateExpiration(), donnees.dateNaissance(), saisie)
				? donnees.dateExpiration().plusYears(PROLONGATION_ANS)
				: donnees.dateExpiration();
		return fin.isBefore(aujourdhui);
	}

}
