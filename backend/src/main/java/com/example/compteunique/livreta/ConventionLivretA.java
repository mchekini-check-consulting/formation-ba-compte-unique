package com.example.compteunique.livreta;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;

import com.example.compteunique.datemetier.DateMetier;

// CU-34 : convention du Livret A présentée à la signature. Sa version et son empreinte SHA-256 sont enregistrées avec
// le Livret A ouvert : elles prouvent quel texte a été signé.
// Texte provisoire du prototype (comme la convention de compte courant, CU-12) : le texte définitif reste à fournir.
public final class ConventionLivretA {

	public static final String VERSION = "V1";

	public static final String TEXTE = """
			Convention de Livret A Hi-Tech Bank (version prototype 1).

			1. Objet : la présente convention fixe les conditions d'ouverture, de fonctionnement et de clôture de \
			votre Livret A, livret d'épargne réglementé.
			2. Détention : une personne ne peut détenir qu'un seul Livret A, tous établissements confondus.
			3. Ouverture : le Livret A est ouvert à la signature de la présente convention, avec votre versement \
			initial (10 € minimum), débité de votre compte courant Hi-Tech Bank.
			4. Plafond : les versements sont limités à 22 950 €, hors intérêts capitalisés.
			5. Rémunération : le taux est fixé par les pouvoirs publics. Les intérêts sont calculés par quinzaine et \
			ajoutés au livret au 31 décembre de chaque année. Ils sont exonérés d'impôt sur le revenu et de \
			prélèvements sociaux.
			6. Frais : l'ouverture, la tenue et la clôture du Livret A sont gratuites.
			7. Durée : la convention est conclue pour une durée indéterminée. Vous pouvez clôturer votre Livret A à \
			tout moment.
			8. Droits : vous disposez d'un délai de rétractation de 14 jours à compter de la signature.
			""";

	public static final String EMPREINTE = empreinte(TEXTE);

	/** Titre de la copie signée dans « Mes documents ». */
	public static final String TITRE = "Convention de Livret A";

	static final String CONDITIONS_PARTICULIERES = """

			Conditions particulières
			Livret A n° %s
			Versement initial : %s, débité de votre compte courant Hi-Tech Bank
			Taux en vigueur à la signature : %s %% net par an
			Plafond des versements : %s
			Attestation de non-détention d'un autre Livret A : donnée le %s

			Signée électroniquement par code SMS le %s (heure de Paris).
			""";

	private static final DateTimeFormatter JOUR_HEURE = DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' H 'h' mm",
			Locale.FRENCH);

	private ConventionLivretA() {
	}

	/**
	 * CU-34 : copie conservée dans « Mes documents » : le texte signé, suivi des conditions particulières du jour de la
	 * signature (numéro, versement initial, taux, plafond, attestation) et de l'horodatage de la signature.
	 */
	static String copieSignee(String numero, long versementCentimes, OffsetDateTime attestationLe,
			OffsetDateTime signeeLe) {
		return TEXTE + CONDITIONS_PARTICULIERES.formatted(numero, DemandeLivretAVue.euros(versementCentimes),
				String.format(Locale.FRENCH, "%.2f", ParametresLivretA.TAUX),
				String.format(Locale.ROOT, "%,d €", ParametresLivretA.PLAFOND).replace(',', ' '), heure(attestationLe),
				heure(signeeLe));
	}

	private static String heure(OffsetDateTime moment) {
		return DateMetier.heureDeParis(moment).format(JOUR_HEURE);
	}

	static String empreinte(String texte) {
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(texte.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 indisponible", e);
		}
	}

}
