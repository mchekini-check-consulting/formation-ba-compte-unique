package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.List;

import com.example.compteunique.credit.DecouvertePretImmobilier.Exemple;
import com.example.compteunique.credit.DecouvertePretImmobilier.Information;
import com.example.compteunique.credit.DecouvertePretImmobilier.Partie;

/**
 * CU-599 : textes de la page « Découvrir le prêt immobilier » et de son PDF. TEXTE PROVISOIRE (PO, 24/12/2026), à valider
 * par la conformité avant toute activation en preprod et prod : changer {@link #VERSION} et {@link #VERSION_DU} à chaque modification.
 */
final class DecouvertePretTexte {

	static final String VERSION = "2026-12-provisoire";
	static final LocalDate VERSION_DU = LocalDate.of(2026, 12, 24);
	static final String AVERTISSEMENT = "Texte provisoire, à valider par la conformité";
	static final String EXEMPLE_INDISPONIBLE = "L'exemple chiffré est momentanément indisponible.";
	/** « Un crédit vous engage et doit être remboursé… » : même texte que le simulateur. */
	static final String ENGAGEMENT = SimulateurImmobilier.MENTIONS.getLast();

	static final List<Partie> PARTIES = List.of(
			partie("À quoi sert un prêt immobilier ?",
					"Un prêt immobilier vous aide à acheter, faire construire ou rénover un logement. Vous le remboursez "
							+ "chaque mois, avec des intérêts : le prix du prêt."),
			new Partie("Les étapes", List.of(), List.of(
					"Simuler : vous estimez la mensualité, la somme à rembourser chaque mois.",
					"Décrire votre projet : le logement, son prix et votre apport, la somme que vous payez vous-même.",
					"Déposer vos documents : vos revenus, vos charges et le logement.",
					"Étude : la banque vérifie que vous pouvez rembourser.",
					"Décision : la banque vous donne sa réponse.",
					"Offre : si la réponse est positive, vous recevez l'offre de prêt, le contrat proposé par la banque.",
					"Réflexion : vous prenez le temps de lire l'offre.",
					"Signature : vous acceptez l'offre.",
					"Versement au notaire : la banque verse l'argent au notaire, qui rédige l'acte de vente.")),
			partie("Les délais",
					"L'offre est valable au moins 30 jours.",
					"Vous avez 10 jours de réflexion : pendant ce délai, vous ne pouvez pas l'accepter.",
					"Si la vente n'est pas conclue dans les 4 mois, le prêt est annulé, sauf délai plus long prévu au "
							+ "contrat."),
			partie("Les frais",
					"Les frais de notaire sont surtout des taxes.",
					"Les frais de dossier paient l'étude de votre demande.",
					"Les frais de garantie paient ce qui protège la banque si le prêt n'est pas remboursé."),
			partie("L'assurance",
					"Elle rembourse le prêt en cas de décès ou d'invalidité, par exemple.",
					"La loi ne l'impose pas, mais la banque peut l'exiger. Vous choisissez librement l'assureur, à garanties "
							+ "équivalentes : l'autre contrat doit vous protéger aussi bien."),
			partie("La garantie",
					"La caution : un organisme paie la banque si vous ne remboursez plus, puis vous réclame la somme.",
					"L'hypothèque : la banque peut faire vendre le logement si vous ne remboursez plus."),
			partie("Le lien avec la vente",
					"La promesse de vente est l'accord signé avant la vente. Elle prévoit une condition d'obtention du prêt, "
							+ "d'un mois au moins.",
					"Si le prêt vous est refusé, vous pouvez renoncer à l'achat et récupérer la somme versée."));

	private DecouvertePretTexte() {
	}

	/** Les 12 points de l'article R313-3 du Code de la consommation, dans son ordre. */
	static List<Information> informations(Exemple e) {
		return List.of(
				point("1. Le prêteur", "Hi-Tech Bank. Adresse à compléter."),
				point("2. À quoi peut servir le prêt",
						"Acheter un logement, le faire construire ou y faire des travaux, sur 10 à 25 ans."),
				point("3. Le taux",
						"Nos prêts sont à taux fixe : le taux qui sert à calculer les intérêts ne change jamais.",
						"Nous ne proposons pas de taux variable, un taux qui peut monter ou baisser pendant le prêt."),
				point("4. Les garanties possibles",
						"Caution. Nature juridique : l'engagement d'un organisme de payer à votre place. Bénéficiaire : la "
								+ "banque. Fonctionnement : vous payez des frais au départ ; une part peut vous être rendue à la "
								+ "fin, sans certitude. Effets : si vous ne remboursez plus, l'organisme paie la banque, puis vous "
								+ "réclame la somme.",
						"Hypothèque. Nature juridique : un droit sur le logement, inscrit par un notaire. Bénéficiaire : la "
								+ "banque. Fonctionnement : vous payez des frais au départ, et d'autres si vous revendez le "
								+ "logement avant la fin du prêt. Effets : si vous ne remboursez plus, la banque peut faire "
								+ "vendre le logement et être payée en priorité."),
				point("5. La monnaie du prêt", "Nos prêts sont en euros seulement."),
				point("6. Un exemple", exemple(e)),
				point("7. Les autres coûts",
						"Le coût total du crédit ne comprend pas les frais de notaire, les frais d'agence et, avec une "
								+ "hypothèque, les frais à payer si vous revendez le logement avant la fin du prêt."),
				point("8. Les remboursements", "Vous remboursez chaque mois, de 120 à 300 fois selon la durée.",
						e == null ? EXEMPLE_INDISPONIBLE : "Dans l'exemple : " + e.mensualites() + " mensualités de "
								+ ExplicationRefusCredit.euros(e.mensualite()) + "."),
				point("9. Rembourser plus tôt",
						"Vous pouvez rembourser tout ou partie du prêt avant la fin. La banque peut demander une indemnité, une "
								+ "somme qui compense une partie des intérêts perdus.",
						"L'indemnité est limitée au plus petit de ces deux montants : 6 mois d'intérêts sur la somme "
								+ "remboursée, ou 3 % du capital restant dû."),
				point("10. L'estimation du logement",
						"La banque peut avoir besoin d'une expertise : l'estimation de la valeur du logement par un "
								+ "professionnel indépendant.",
						"La banque s'en charge. Ces frais peuvent être à votre charge ; leur montant vous est indiqué avant. "
								+ "Montant à compléter par la conformité."),
				point("11. Les services liés au prêt",
						"La banque peut exiger une assurance du prêt. Vous pouvez la prendre chez l'assureur de votre choix, à "
								+ "garanties équivalentes."),
				point("12. Si vous ne respectez pas le contrat",
						"Des pénalités peuvent s'ajouter aux sommes dues. Vous pouvez être inscrit au fichier des incidents de "
								+ "remboursement, consulté par les banques. En dernier recours, le logement peut être vendu."));
	}

	private static String exemple(Exemple e) {
		if (e == null) {
			return EXEMPLE_INDISPONIBLE;
		}
		return "Pour un prêt de " + ExplicationRefusCredit.euros(e.montant()) + " sur " + e.dureeAns()
				+ " ans, avec une caution : coût total du crédit de " + ExplicationRefusCredit.euros(e.coutTotal())
				+ ", montant total dû de " + ExplicationRefusCredit.euros(e.totalDu()) + ", TAEG de "
				+ OffrePretTexte.pct(e.taegPct()) + ". Le TAEG est le coût total du crédit, exprimé en pourcentage par an.";
	}

	private static Partie partie(String titre, String... paragraphes) {
		return new Partie(titre, List.of(paragraphes), List.of());
	}

	private static Information point(String titre, String... paragraphes) {
		return new Information(titre, List.of(paragraphes));
	}

}
