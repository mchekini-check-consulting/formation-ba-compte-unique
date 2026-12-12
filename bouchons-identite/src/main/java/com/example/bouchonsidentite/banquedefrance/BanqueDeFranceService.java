package com.example.bouchonsidentite.banquedefrance;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.Consultation;
import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.LigneJournal;
import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.ReponseBanqueDeFrance;
import com.example.bouchonsidentite.commun.Textes;
import com.example.bouchonsidentite.logging.Loggable;

// CU-373 : bouchon de la consultation des fichiers de la Banque de France (incidents de paiement), pour tester
// le crédit à la consommation (epic CU-353) sans données réelles. Le cas choisi par la testeuse donne la réponse :
//   SANS_INCIDENT -> « aucun incident de paiement »
//   INCIDENT      -> « incident de paiement » (critère 1)
//   INDISPONIBLE  -> service indisponible
// Chaque consultation est inscrite au journal de test, marquée « simulée » (critère 2) ; jamais l'identité.
@Service
@Loggable
public class BanqueDeFranceService {

	private final ConsultationBanqueDeFranceRepository consultations;
	private final Clock horloge;

	public BanqueDeFranceService(ConsultationBanqueDeFranceRepository consultations, Clock horloge) {
		this.consultations = consultations;
		this.horloge = horloge;
	}

	public ReponseBanqueDeFrance consulter(Consultation demande) {
		if (demande == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "demande obligatoire");
		}
		String demandeId = Textes.obligatoire(demande.demandeId(), "demandeId");
		Textes.obligatoire(demande.nom(), "nom");
		Textes.obligatoire(demande.prenoms(), "prenoms");
		if (demande.dateNaissance() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dateNaissance obligatoire");
		}
		CasBanqueDeFrance cas = demande.casDeTest() == null ? CasBanqueDeFrance.SANS_INCIDENT : demande.casDeTest();
		return switch (cas) {
			case SANS_INCIDENT -> tracer(demandeId, cas, ResultatBanqueDeFrance.AUCUN_INCIDENT,
					"Aucun incident de paiement");
			case INCIDENT -> tracer(demandeId, cas, ResultatBanqueDeFrance.INCIDENT_DE_PAIEMENT,
					"Incident de paiement");
			case INDISPONIBLE -> tracer(demandeId, cas, ResultatBanqueDeFrance.INDISPONIBLE,
					"Service de la Banque de France indisponible");
		};
	}

	/** Journal de test : les consultations d'une demande, ou les 100 dernières si aucune demande n'est donnée. */
	public List<LigneJournal> journal(String demandeId) {
		List<ConsultationBanqueDeFrance> traces = demandeId == null || demandeId.isBlank()
				? consultations.findTop100ByOrderByConsulteLeDescIdDesc()
				: consultations.findByDemandeIdOrderByConsulteLeDescIdDesc(demandeId.trim());
		return traces.stream().map(LigneJournal::de).toList();
	}

	private ReponseBanqueDeFrance tracer(String demandeId, CasBanqueDeFrance cas, ResultatBanqueDeFrance resultat,
			String message) {
		ConsultationBanqueDeFrance trace = consultations.save(new ConsultationBanqueDeFrance(
				UUID.randomUUID().toString(), demandeId, cas, resultat, OffsetDateTime.now(horloge)));
		return new ReponseBanqueDeFrance(trace.getConsultationId(), resultat, trace.isSimulee(), message,
				trace.getConsulteLe());
	}

}
