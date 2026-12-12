package com.example.bouchonsidentite.banquedefrance;

import java.time.LocalDate;
import java.time.OffsetDateTime;

// Corps des requêtes et réponses du bouchon de la Banque de France (CU-373).
public final class BanqueDeFranceRequetes {

	private BanqueDeFranceRequetes() {
	}

	/**
	 * POST /banque-de-france/consultations : personne consultée pour une demande de crédit. L'identité est
	 * vérifiée (obligatoire) mais jamais enregistrée. casDeTest facultatif, SANS_INCIDENT par défaut.
	 */
	public record Consultation(String demandeId, String nom, String prenoms, LocalDate dateNaissance,
			CasBanqueDeFrance casDeTest) {
	}

	/** simulee vaut toujours true : la réponse ne vient pas de la Banque de France. */
	public record ReponseBanqueDeFrance(String consultationId, ResultatBanqueDeFrance resultat, boolean simulee,
			String message, OffsetDateTime consulteLe) {
	}

	/** Une ligne du journal de test : GET /banque-de-france/consultations. */
	public record LigneJournal(String consultationId, String demandeId, CasBanqueDeFrance casDeTest,
			ResultatBanqueDeFrance resultat, boolean simulee, OffsetDateTime consulteLe) {

		static LigneJournal de(ConsultationBanqueDeFrance trace) {
			return new LigneJournal(trace.getConsultationId(), trace.getDemandeId(), trace.getCasDeTest(),
					trace.getResultat(), trace.isSimulee(), trace.getConsulteLe());
		}
	}

}
