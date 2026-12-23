package com.example.compteunique.clausedeces;

import java.util.Map;

/**
 * Texte de la clause standard, à un seul endroit et numéroté. Texte provisoire : validation juridique en attente. Pour le
 * changer, ajouter une version et la rendre actuelle ; ne jamais modifier une version déjà signée.
 */
public record ClauseStandard(String version, String texte) {

	private static final Map<String, String> TEXTES = Map.of("1",
			"mon conjoint ou partenaire de Pacs, à défaut mes enfants, à défaut mes héritiers");

	/** Version proposée aujourd'hui. */
	public static final ClauseStandard ACTUELLE = new ClauseStandard("1", TEXTES.get("1"));

	/** Texte d'une version signée ; vide sans version (autre type de clause). */
	public static String texte(String version) {
		return version == null ? null : TEXTES.get(version);
	}

}
