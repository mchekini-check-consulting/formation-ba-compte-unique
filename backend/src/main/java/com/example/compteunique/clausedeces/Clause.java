package com.example.compteunique.clausedeces;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.beneficiaire.NomTitulaire;
import com.example.compteunique.dossier.Dossier;

/**
 * CU-343 / CU-620 : contenu d'une clause bénéficiaire et ses contrôles, communs à la souscription et à la modification
 * après signature. versionTexte : clause standard seulement ; bénéficiaires : personnes nommées seulement.
 */
public record Clause(TypeClause type, String versionTexte, List<Beneficiaire> beneficiaires) {

	public static final Clause AUCUNE = new Clause(TypeClause.AUCUN, null, List.of());

	public static final String QUOTES_PARTS = "Les quotes-parts doivent totaliser 100 %";
	public static final String BENEFICIAIRE_INCOMPLET = "Indiquez le nom, le prénom, la date de naissance et la "
			+ "quote-part de chaque bénéficiaire.";
	public static final String TROP_DE_BENEFICIAIRES = "10 bénéficiaires au plus.";
	public static final String NAISSANCE_FUTURE = "La date de naissance d'un bénéficiaire ne peut pas être dans le futur.";
	public static final String EN_DOUBLE = "Un même bénéficiaire est indiqué deux fois.";
	public static final String ELLE_MEME = "Vous ne pouvez pas vous désigner vous-même comme bénéficiaire.";
	static final String TYPE_REQUIS = "Choisissez votre clause bénéficiaire.";

	/** CU-543 : code lisible de chaque refus, pour les logs métier. */
	public static final Map<String, String> MOTIFS = Map.of(QUOTES_PARTS, "QUOTES_PARTS_INVALIDES",
			BENEFICIAIRE_INCOMPLET, "BENEFICIAIRE_INCOMPLET", TROP_DE_BENEFICIAIRES, "TROP_DE_BENEFICIAIRES",
			NAISSANCE_FUTURE, "NAISSANCE_FUTURE", EN_DOUBLE, "BENEFICIAIRE_EN_DOUBLE", ELLE_MEME,
			"BENEFICIAIRE_TITULAIRE", TYPE_REQUIS, "CLAUSE_MANQUANTE");

	private static final BigDecimal CENT_POUR_CENT = new BigDecimal("100");
	private static final int BENEFICIAIRES_MAX = 10;
	private static final int NOM_LONGUEUR_MAX = 70;
	private static final int DECIMALES_MAX = 2;

	/** Clause contrôlée et mise en forme ; {@link DemandeRefusee} avec le message à afficher sinon. */
	public static Clause valider(TypeClause type, List<Beneficiaire> saisis, Dossier titulaire, LocalDate aujourdhui) {
		return switch (type) {
			case null -> throw refus(TYPE_REQUIS);
			case AUCUN -> AUCUNE;
			case STANDARD -> new Clause(TypeClause.STANDARD, ClauseStandard.ACTUELLE.version(), List.of());
			case NOMMEE -> new Clause(TypeClause.NOMMEE, null, nommes(saisis, titulaire, aujourdhui));
		};
	}

	/** Même clause, sans tenir compte des accents, des majuscules, des espaces ni de l'ordre des personnes. */
	public boolean memeQue(Clause autre) {
		return cles().equals(autre.cles());
	}

	private List<String> cles() {
		return Stream.concat(Stream.of(type + "|" + versionTexte),
				beneficiaires.stream().map(b -> personne(b) + "|" + b.quotePartPct().stripTrailingZeros().toPlainString())
						.sorted())
				.toList();
	}

	private static List<Beneficiaire> nommes(List<Beneficiaire> saisis, Dossier titulaire, LocalDate aujourdhui) {
		if (saisis == null || saisis.isEmpty()) {
			throw refus(BENEFICIAIRE_INCOMPLET);
		}
		if (saisis.size() > BENEFICIAIRES_MAX) {
			throw refus(TROP_DE_BENEFICIAIRES);
		}
		List<Beneficiaire> valides = saisis.stream().map(Clause::complet).toList();
		Set<String> personnes = new HashSet<>();
		for (Beneficiaire b : valides) {
			if (b.dateNaissance().isAfter(aujourdhui)) {
				throw refus(NAISSANCE_FUTURE);
			}
			if (estTitulaire(b, titulaire)) {
				throw refus(ELLE_MEME);
			}
			if (!personnes.add(personne(b))) {
				throw refus(EN_DOUBLE);
			}
		}
		BigDecimal total = valides.stream().map(Beneficiaire::quotePartPct).reduce(BigDecimal.ZERO, BigDecimal::add);
		if (total.compareTo(CENT_POUR_CENT) != 0) {
			throw refus(QUOTES_PARTS);
		}
		return valides;
	}

	/** Une ligne, noms sans espaces superflus ; refusée si incomplète ou hors limites. */
	private static Beneficiaire complet(Beneficiaire b) {
		if (b == null || !nomValide(b.nom()) || !nomValide(b.prenom()) || b.dateNaissance() == null
				|| !partValide(b.quotePartPct())) {
			throw refus(BENEFICIAIRE_INCOMPLET);
		}
		return new Beneficiaire(b.nom().strip(), b.prenom().strip(), b.dateNaissance(),
				b.quotePartPct().setScale(DECIMALES_MAX));
	}

	private static boolean nomValide(String saisi) {
		return saisi != null && !NomTitulaire.normaliser(saisi).isEmpty() && saisi.strip().length() <= NOM_LONGUEUR_MAX;
	}

	private static boolean partValide(BigDecimal part) {
		return part != null && part.signum() > 0 && part.compareTo(CENT_POUR_CENT) <= 0
				&& part.stripTrailingZeros().scale() <= DECIMALES_MAX;
	}

	private static String personne(Beneficiaire b) {
		return NomTitulaire.normaliser(b.nom()) + "|" + NomTitulaire.normaliser(b.prenom()) + "|" + b.dateNaissance();
	}

	/** Même date de naissance, même nom (de naissance ou d'usage) et même prénom (tous ses prénoms, ou le premier). */
	private static boolean estTitulaire(Beneficiaire b, Dossier titulaire) {
		String prenoms = titulaire.getPrenoms() == null ? "" : titulaire.getPrenoms().strip();
		return b.dateNaissance().equals(titulaire.getDateNaissance())
				&& (NomTitulaire.correspondent(b.nom(), titulaire.getNomNaissance())
						|| NomTitulaire.correspondent(b.nom(), titulaire.getNomUsage()))
				&& (NomTitulaire.correspondent(b.prenom(), prenoms)
						|| NomTitulaire.correspondent(b.prenom(), prenoms.split("[\\s,]+")[0]));
	}

	private static DemandeRefusee refus(String message) {
		return new DemandeRefusee(HttpStatus.BAD_REQUEST, message);
	}

}
