package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.example.compteunique.datemetier.DateMetier;

/**
 * CU-367 : courrier « Explication du refus de votre demande de crédit », déposé dans « Mes documents » à la demande
 * de la cliente (choix BA du 15/12/2026) : motif, taux d'endettement calculé, seuil appliqué et montants retenus.
 */
final class ExplicationRefusCredit {

	static final String TITRE = "Explication du refus de votre demande de crédit";
	static final String VERSION = "2026-12";

	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.FRENCH);

	private ExplicationRefusCredit() {
	}

	static String texte(DemandeCredit d) {
		StringBuilder t = new StringBuilder(800);
		t.append("Hi-Tech Bank — ").append(TITRE).append("\n\n")
				.append("Demande du ").append(jour(d.getDemandeeLe())).append(" : prêt personnel de ")
				.append(euros(d.getMontant())).append(" sur ").append(d.getDureeMois()).append(" mois.\n")
				.append("Décision du ").append(jour(d.getDecideeLe() == null ? d.getDemandeeLe() : d.getDecideeLe()))
				.append(" : demande refusée.\n")
				.append("Motif : ").append(d.getMotif()).append(".\n\n");
		if (DemandeCreditCliente.HORS_CADRE.equals(d.getMotif())) {
			t.append("Le montant d'un prêt personnel doit être compris entre ").append(euros(SimulateurCredit.MONTANT_MIN))
					.append(" et ").append(euros(SimulateurCredit.MONTANT_MAX)).append(".\n");
		}
		if (d.getTauxEndettement() != null) {
			t.append("Votre taux d'endettement calculé est de ").append(pct(d.getTauxEndettement()))
					.append(" ; le seuil appliqué par Hi-Tech Bank est de ").append(pct(d.getSeuilEndettement()))
					.append(".\n");
		}
		if (d.getRevenusNets() != null) {
			t.append("Montants retenus, par mois : revenus nets ").append(euros(d.getRevenusNets()))
					.append(" ; loyer ou crédit immobilier ").append(euros(d.getLoyerOuCreditImmobilier()))
					.append(" ; crédits en cours ").append(euros(d.getCreditsEnCours()))
					.append(" ; nouvelle mensualité ").append(euros(d.getMensualite())).append(".\n")
					.append("Taux d'endettement = (loyer ou crédit immobilier + crédits en cours + nouvelle mensualité)")
					.append(" ÷ revenus nets.\n");
		}
		if (DecisionCredit.INCIDENT.equals(d.getMotif())) {
			t.append("La consultation du fichier des incidents de remboursement des crédits aux particuliers de la")
					.append(" Banque de France a fait apparaître un incident de paiement à votre nom.\n");
		}
		t.append("\nVous pouvez faire une nouvelle demande si votre situation change. Pour toute question, contactez")
				.append(" votre conseiller.\n");
		return t.toString();
	}

	private static String jour(java.time.OffsetDateTime le) {
		return DateMetier.heureDeParis(le).format(JOUR);
	}

	/** « 10 000,00 € ». */
	static String euros(BigDecimal montant) {
		BigDecimal m = montant.setScale(2, RoundingMode.HALF_UP);
		String entier = m.toBigInteger().toString().replaceAll("\\B(?=(\\d{3})+(?!\\d))", " ");
		String centimes = m.toPlainString().substring(m.toPlainString().indexOf('.') + 1);
		return entier + "," + centimes + " €";
	}

	/** « 27,9 % ». */
	static String pct(BigDecimal taux) {
		return taux.setScale(1, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " %";
	}

}
