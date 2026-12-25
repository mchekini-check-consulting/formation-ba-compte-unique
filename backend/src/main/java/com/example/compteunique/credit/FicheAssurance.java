package com.example.compteunique.credit;

import java.util.List;

import org.springframework.stereotype.Component;

import com.example.compteunique.fonctionnalites.Fonctionnalites;

/**
 * CU-606 : fiche d'information sur l'assurance emprunteur, mise en PDF par l'écran (dossier et simulateurs). Texte provisoire,
 * à valider par la conformité.
 */
@Component
public class FicheAssurance {

	static final String VERSION_PROVISOIRE = "Version provisoire";

	private static final List<Partie> PARTIES = List.of(
			new Partie("À quoi sert-elle ?", "L'assurance emprunteur rembourse le prêt, en tout ou partie, en cas de décès, "
					+ "d'invalidité ou d'arrêt de travail, selon les garanties choisies. La loi ne l'impose pas, mais la banque "
					+ "peut l'exiger."),
			new Partie("Garanties exigées par Hi-Tech Bank", "Résidence principale ou secondaire : décès, perte totale "
					+ "d'autonomie, invalidité, arrêt de travail.", "Logement à louer : décès, perte totale d'autonomie.",
					"La garantie perte d'emploi n'est pas exigée."),
			new Partie("Ce que veulent dire ces mots", "Perte totale d'autonomie : vous ne pouvez plus travailler et vous avez "
					+ "besoin d'une aide pour les gestes de tous les jours.",
					"Invalidité : votre capacité à travailler est réduite durablement.",
					"Arrêt de travail : vous ne pouvez pas travailler pendant un temps."),
			new Partie("Vous êtes libre de choisir", "Vous pouvez prendre l'assurance de la banque ou celle d'un autre assureur. "
					+ "La banque accepte un autre contrat si ses garanties sont équivalentes.",
					"Elle répond sous 10 jours ouvrés, et un refus est écrit et expliqué. La banque ne demande aucun frais pour "
							+ "étudier un autre contrat.",
					"Le taux de votre prêt ne change pas selon votre choix."),
			new Partie("Comparer les prix", "Regardez le coût par mois, sur 8 ans, au total, et le taux annuel de l'assurance : la "
					+ "part du TAEG due à l'assurance. Le TAEG est le coût total du crédit, en pourcentage par an."),
			new Partie("Questions de santé", "L'assureur n'en pose pas si votre part assurée, avec vos prêts immobiliers en cours, "
					+ "ne dépasse pas 200\u00a0000\u00a0€ et si le prêt se termine avant vos 60 ans.",
					"Sinon, il vous les pose directement : la banque ne reçoit pas vos réponses."),
			new Partie("Document d'information", "Il ne vaut ni offre de prêt ni offre d'assurance."));

	private final Fonctionnalites fonctionnalites;

	public FicheAssurance(Fonctionnalites fonctionnalites) {
		this.fonctionnalites = fonctionnalites;
	}

	public record Partie(String titre, List<String> paragraphes) {

		Partie(String titre, String... paragraphes) {
			this(titre, List.of(paragraphes));
		}

	}

	/** mention : vide en preprod et prod. */
	public record Fiche(String titre, String mention, List<Partie> parties) {
	}

	public Fiche lire() {
		boolean environnementDeTest = Boolean.TRUE.equals(fonctionnalites.etats().get("outils-test"));
		return new Fiche("L'assurance de votre prêt immobilier", environnementDeTest ? VERSION_PROVISOIRE : null, PARTIES);
	}

}
