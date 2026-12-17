package com.example.compteunique.credit;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.example.compteunique.datemetier.DateMetier;

/**
 * CU-368 : texte de l'offre de prêt copiée dans « Mes documents ». TEXTE PROVISOIRE (choix BA du 15/12/2026), à faire
 * relire par le service juridique : changer {@link #VERSION} quand le texte officiel sera fourni.
 */
final class OffrePretTexte {

	static final String TITRE = "Offre de prêt personnel";
	static final String VERSION = "2026-12-provisoire";
	static final int VALIDITE_JOURS = 15;
	static final String RETRACTATION = "Vous disposez d'un délai de 14 jours calendaires à compter de l'acceptation de "
			+ "cette offre pour renoncer à votre crédit, sans avoir à vous justifier.";

	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.FRENCH);

	private OffrePretTexte() {
	}

	static String texte(OffrePret o) {
		return "Hi-Tech Bank — " + TITRE + " (version " + VERSION + ")\n\n"
				+ "Prêteur : " + FicheInformationCredit.PRETEUR + "\n"
				+ "Type de crédit : " + FicheInformationCredit.TYPE_CREDIT + "\n\n"
				+ "Montant du crédit : " + ExplicationRefusCredit.euros(o.getMontant()) + "\n"
				+ "Durée : " + o.getDureeMois() + " mois, soit " + o.getDureeMois() + " mensualités de "
				+ ExplicationRefusCredit.euros(o.getMensualite()) + ", assurance emprunteur comprise\n"
				+ "Taux débiteur fixe : " + pct(o.getTauxNominal()) + " par an\n"
				+ "Assurance emprunteur : " + pct(o.getTauxAssurance()) + " par an du montant emprunté\n"
				+ "TAEG : " + pct(o.getTaeg()) + "\n"
				+ "Coût total du crédit : " + ExplicationRefusCredit.euros(o.getCoutTotal()) + "\n"
				+ "Montant total dû : " + ExplicationRefusCredit.euros(o.getMontantTotalDu()) + "\n\n"
				+ "Offre envoyée le " + jour(o.getEnvoyeeLe()) + ", valable jusqu'au " + jour(o.getExpireLe())
				+ " (" + VALIDITE_JOURS + " jours). Passé ce délai, une nouvelle demande est nécessaire.\n\n"
				+ "Droit de rétractation : " + RETRACTATION + "\n\n"
				+ "Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous "
				+ "engager.\n\n"
				+ "Document provisoire : il sera remplacé par l'offre de prêt officielle.\n";
	}

	private static String jour(java.time.OffsetDateTime le) {
		return DateMetier.heureDeParis(le).format(JOUR);
	}

	/** « 6,21 % » (deux décimales, comme la fiche d'information). */
	static String pct(java.math.BigDecimal taux) {
		return taux.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " %";
	}

}
