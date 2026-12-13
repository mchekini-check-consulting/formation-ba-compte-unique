package com.example.compteunique.dossier;

import java.time.LocalDate;
import java.util.regex.Pattern;

import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.TypePiece;

/**
 * Corrections du parcours d'ouverture (PO, 13/12/2026) : code postal par pays, bornes de la date de naissance, validité
 * de la pièce avec l'exception des cartes nationales d'identité françaises prolongées de 5 ans. Mêmes règles que
 * l'écran (frontend : identification/regles.ts) et que le bouchon de vérification de la pièce.
 */
public final class ReglesIdentite {

	public static final int AGE_MAJORITE = 18;
	public static final int AGE_MAXIMUM = 120;
	public static final String CODE_POSTAL_INVALIDE = "Code postal invalide";
	public static final String NAISSANCE_INVALIDE = "Date de naissance invalide";
	public static final String MINEURE = "Vous devez être majeure pour ouvrir un compte";
	public static final String PIECE_EXPIREE = "Votre pièce d'identité est expirée";

	/** Cartes délivrées à une majeure du 02/01/2004 au 31/12/2013 : date imprimée du 02/01/2014 au 31/12/2023. */
	static final LocalDate PROLONGATION_DEBUT = LocalDate.of(2014, 1, 2);
	static final LocalDate PROLONGATION_FIN = LocalDate.of(2023, 12, 31);
	static final int DUREE_CARTE_ANS = 10;
	static final int PROLONGATION_ANS = 5;

	private static final String PAYS_FRANCE = "France";
	private static final String PAYS_BELGIQUE = "Belgique";
	private static final int CP_FRANCE_MIN = 1000;
	private static final int CP_FRANCE_MAX = 98_999;
	private static final int CP_BELGIQUE_MIN = 1000;
	private static final Pattern CINQ_CHIFFRES = Pattern.compile("\\d{5}");
	private static final Pattern QUATRE_CHIFFRES = Pattern.compile("\\d{4}");
	private static final Pattern AUTRE_PAYS = Pattern.compile("[A-Za-z0-9 -]{3,10}");
	private static final Pattern PAS_QUE_DES_ZEROS = Pattern.compile(".*[A-Za-z1-9].*");

	private ReglesIdentite() {
	}

	/**
	 * France : 5 chiffres de 01000 à 98999 ; Belgique : 4 chiffres de 1000 à 9999 ; autres pays : 3 à 10 caractères
	 * (lettres, chiffres, espace ou tiret), jamais uniquement des zéros.
	 */
	public static boolean codePostalValide(String codePostal, String paysAdresse) {
		if (codePostal == null) {
			return false;
		}
		String cp = codePostal.trim();
		if (PAYS_FRANCE.equals(paysAdresse)) {
			return CINQ_CHIFFRES.matcher(cp).matches() && Integer.parseInt(cp) >= CP_FRANCE_MIN
					&& Integer.parseInt(cp) <= CP_FRANCE_MAX;
		}
		if (PAYS_BELGIQUE.equals(paysAdresse)) {
			return QUATRE_CHIFFRES.matcher(cp).matches() && Integer.parseInt(cp) >= CP_BELGIQUE_MIN;
		}
		return AUTRE_PAYS.matcher(cp).matches() && PAS_QUE_DES_ZEROS.matcher(cp).matches();
	}

	/** Message d'erreur de la date de naissance (pas de date future, majeure, 120 ans au plus), ou null. */
	public static String erreurNaissance(LocalDate naissance, LocalDate aujourdhui) {
		if (naissance.isAfter(aujourdhui) || naissance.isBefore(aujourdhui.minusYears(AGE_MAXIMUM))) {
			return NAISSANCE_INVALIDE;
		}
		return naissance.isAfter(aujourdhui.minusYears(AGE_MAJORITE)) ? MINEURE : null;
	}

	/** Carte nationale d'identité française délivrée à une majeure entre le 02/01/2004 et le 31/12/2013. */
	public static boolean carteProlongee(LocalDate imprimee, TypePiece type, Nationalite nationalite,
			LocalDate naissance) {
		boolean carteFrancaise = type == TypePiece.CARTE_NATIONALE_IDENTITE && nationalite == Nationalite.FRANCE;
		if (!carteFrancaise || naissance == null || !imprimeePendantLaProlongation(imprimee)) {
			return false;
		}
		return !naissance.plusYears(AGE_MAJORITE).isAfter(imprimee.minusYears(DUREE_CARTE_ANS));
	}

	private static boolean imprimeePendantLaProlongation(LocalDate imprimee) {
		return !imprimee.isBefore(PROLONGATION_DEBUT) && !imprimee.isAfter(PROLONGATION_FIN);
	}

	/** Dernier jour de validité : la date imprimée, ou la date imprimée + 5 ans pour une carte prolongée. */
	public static LocalDate finDeValidite(LocalDate imprimee, TypePiece type, Nationalite nationalite,
			LocalDate naissance) {
		return carteProlongee(imprimee, type, nationalite, naissance) ? imprimee.plusYears(PROLONGATION_ANS)
				: imprimee;
	}

	/** La pièce est valide jusqu'à son dernier jour de validité inclus. */
	public static boolean pieceValide(LocalDate imprimee, TypePiece type, Nationalite nationalite, LocalDate naissance,
			LocalDate aujourdhui) {
		return !finDeValidite(imprimee, type, nationalite, naissance).isBefore(aujourdhui);
	}

}
