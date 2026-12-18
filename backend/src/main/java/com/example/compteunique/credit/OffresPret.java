package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.example.compteunique.beneficiaire.DemandeRefusee;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-368 : offre de prêt d'une demande acceptée (CU-367), préparée dans la même opération que la décision (choix BA
 * du 15/12/2026). Conditions de la simulation : montant, durée et nombre de mensualités, mensualité, TAEG, coût
 * total, montant total dû, délai de rétractation de 14 jours. TAEG au-dessus du taux d'usure en vigueur (CU-374) :
 * offre « Bloquée », rien n'est envoyé, anomalie dans les logs métier. Sinon « Envoyée », valable 15 jours (date
 * métier), copie dans « Mes documents ». Une offre envoyée depuis plus de 15 jours est « Expirée » ; le refus de signer
 * une offre expirée est fait à la signature (CU-369, {@link #exigerValide}).
 */
@Service
@Loggable
public class OffresPret {

	static final String EN_VERIFICATION = "Votre offre est en cours de vérification par nos services.";
	static final String EXPIREE = "Cette offre a expiré le %s : faites une nouvelle demande.";
	static final String DEJA_ACCEPTEE = "Votre offre est déjà acceptée.";

	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.FRENCH);

	/**
	 * Offre affichée ; statut « Envoyée », « Expirée », « Acceptée » (CU-369, accepteeLe) ou « Bloquée » (alors sans
	 * conditions ni dates). codeEnvoyeLe : code de signature en cours (CU-369).
	 */
	public record Offre(String statut, BigDecimal montant, Integer dureeMois, BigDecimal mensualite,
			BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct, BigDecimal taegPct, BigDecimal coutTotal,
			BigDecimal montantTotalDu, OffsetDateTime envoyeeLe, OffsetDateTime expireLe, String retractation,
			String version, String message, OffsetDateTime accepteeLe, OffsetDateTime codeEnvoyeLe) {
	}

	private final OffrePretRepository offres;
	private final TauxUsure tauxUsure;
	private final MesDocuments documents;
	private final DateMetier dateMetier;

	public OffresPret(OffrePretRepository offres, TauxUsure tauxUsure, MesDocuments documents, DateMetier dateMetier) {
		this.offres = offres;
		this.tauxUsure = tauxUsure;
		this.documents = documents;
		this.dateMetier = dateMetier;
	}

	/** Critères 1 et 2 : offre de la demande acceptée (celle déjà préparée s'il y en a une). */
	@LogMetier(message = "offre de prêt envoyée", messageEchec = "offre de prêt non préparée")
	public OffrePret preparer(DemandeCredit demande, SimulationCredit simulation) {
		Optional<OffrePret> existante = offres.findByDemandeId(demande.getId());
		if (existante.isPresent()) {
			Activite.sansLigne();
			return existante.get();
		}
		OffsetDateTime maintenant = maintenant();
		BigDecimal usure = tauxUsure.enVigueur();
		OffrePret offre = new OffrePret(demande, simulation, usure, maintenant);
		Activite.cliente(simulation.getCustomerId());
		if (simulation.getTaegPct().compareTo(usure) > 0) {
			Activite.refus("offre de prêt bloquée : TAEG au-dessus du taux d'usure", "TAEG_SUPERIEUR_USURE");
			return offres.save(offre);
		}
		offre.envoyer(maintenant, maintenant.plusDays(OffrePretTexte.VALIDITE_JOURS));
		OffrePret enregistree = offres.save(offre);
		documents.conserver(simulation.getCustomerId(), new NouveauDocument(TypeDocument.OFFRE_PRET,
				OffrePretTexte.TITRE, OffrePretTexte.VERSION, OffrePretTexte.texte(enregistree), maintenant, null));
		return enregistree;
	}

	/** Offre de la demande, telle que la cliente la voit à la date métier. */
	Optional<Offre> vue(DemandeCredit demande) {
		return offres.findByDemandeId(demande.getId()).map(this::vue);
	}

	/** CU-368 critère 3 et CU-369 : seule une offre envoyée, non expirée et pas encore acceptée peut être signée. */
	void exigerValide(OffrePret offre) {
		if (OffrePret.ACCEPTEE.equals(offre.getStatut())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DEJA_ACCEPTEE);
		}
		Offre vue = vue(offre);
		if (vue.message() != null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, vue.message());
		}
	}

	Offre vue(OffrePret o) {
		if (OffrePret.BLOQUEE.equals(o.getStatut())) {
			return new Offre("Bloquée", null, null, null, null, null, null, null, null, null, null, null,
					o.getVersion(), EN_VERIFICATION, null, null);
		}
		boolean acceptee = OffrePret.ACCEPTEE.equals(o.getStatut());
		boolean expiree = o.estExpiree(maintenant());
		String statut = acceptee ? "Acceptée" : expiree ? "Expirée" : "Envoyée";
		return new Offre(statut, o.getMontant(), o.getDureeMois(), o.getMensualite(), o.getTauxNominal(),
				o.getTauxAssurance(), o.getTaeg(), o.getCoutTotal(), o.getMontantTotalDu(),
				DateMetier.heureDeParis(o.getEnvoyeeLe()), DateMetier.heureDeParis(o.getExpireLe()),
				OffrePretTexte.RETRACTATION, o.getVersion(),
				expiree ? EXPIREE.formatted(DateMetier.heureDeParis(o.getExpireLe()).format(JOUR)) : null,
				acceptee ? DateMetier.heureDeParis(o.getAccepteeLe()) : null,
				o.getCodeEnvoyeLe() == null ? null : DateMetier.heureDeParis(o.getCodeEnvoyeLe()));
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
