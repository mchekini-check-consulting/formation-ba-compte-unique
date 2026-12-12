package com.example.bouchonsidentite.banquedefrance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.Consultation;
import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.LigneJournal;
import com.example.bouchonsidentite.banquedefrance.BanqueDeFranceRequetes.ReponseBanqueDeFrance;

// CU-373 : un cas de test par critère d'acceptation du bouchon de la Banque de France.
class BanqueDeFranceServiceTest {

	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneId.of("Europe/Paris"));

	private final ConsultationBanqueDeFranceRepository consultations = mock(ConsultationBanqueDeFranceRepository.class);
	private final BanqueDeFranceService service = new BanqueDeFranceService(consultations, HORLOGE);
	private final List<ConsultationBanqueDeFrance> traces = new ArrayList<>();

	@BeforeEach
	void enregistrementSimule() {
		when(consultations.save(any(ConsultationBanqueDeFrance.class))).thenAnswer(invocation -> {
			traces.add(invocation.getArgument(0));
			return invocation.getArgument(0);
		});
	}

	private static Consultation personne(CasBanqueDeFrance cas) {
		return new Consultation("credit-1", "Cliente-A", "Test", LocalDate.of(1990, 5, 14), cas);
	}

	@Test
	void critere1IncidentChoisiDonneUnIncidentDePaiement() {
		ReponseBanqueDeFrance reponse = service.consulter(personne(CasBanqueDeFrance.INCIDENT));
		assertEquals(ResultatBanqueDeFrance.INCIDENT_DE_PAIEMENT, reponse.resultat());
		assertEquals("Incident de paiement", reponse.message());
		assertTrue(reponse.simulee());
	}

	@ParameterizedTest
	@CsvSource({ "SANS_INCIDENT, AUCUN_INCIDENT, Aucun incident de paiement",
			"INDISPONIBLE, INDISPONIBLE, Service de la Banque de France indisponible" })
	void sansIncidentEtIndisponible(CasBanqueDeFrance cas, ResultatBanqueDeFrance attendu, String message) {
		ReponseBanqueDeFrance reponse = service.consulter(personne(cas));
		assertEquals(attendu, reponse.resultat());
		assertEquals(message, reponse.message());
		assertEquals(cas, traces.get(0).getCasDeTest());
	}

	@Test
	void sansCasDeTestAucunIncident() {
		assertEquals(ResultatBanqueDeFrance.AUCUN_INCIDENT, service.consulter(personne(null)).resultat());
		assertEquals(CasBanqueDeFrance.SANS_INCIDENT, traces.get(0).getCasDeTest());
	}

	@Test
	void critere2ConsultationEnregistreeEtMarqueeSimulee() {
		ReponseBanqueDeFrance reponse = service.consulter(personne(CasBanqueDeFrance.INCIDENT));
		ConsultationBanqueDeFrance trace = traces.get(0);
		assertNotNull(reponse.consultationId());
		assertEquals(reponse.consultationId(), trace.getConsultationId());
		assertEquals("credit-1", trace.getDemandeId());
		assertEquals(CasBanqueDeFrance.INCIDENT, trace.getCasDeTest());
		assertEquals(ResultatBanqueDeFrance.INCIDENT_DE_PAIEMENT, trace.getResultat());
		assertTrue(trace.isSimulee());
		assertEquals(OffsetDateTime.now(HORLOGE), trace.getConsulteLe());
		assertEquals(OffsetDateTime.now(HORLOGE), reponse.consulteLe());
		assertNull(trace.getId());
	}

	@Test
	void journalDUneDemandeOuDesDernieresConsultations() {
		ConsultationBanqueDeFrance trace = new ConsultationBanqueDeFrance("c-1", "credit-1",
				CasBanqueDeFrance.INCIDENT, ResultatBanqueDeFrance.INCIDENT_DE_PAIEMENT, OffsetDateTime.now(HORLOGE));
		when(consultations.findByDemandeIdOrderByConsulteLeDescIdDesc("credit-1")).thenReturn(List.of(trace));
		when(consultations.findTop100ByOrderByConsulteLeDescIdDesc()).thenReturn(List.of(trace, trace));

		List<LigneJournal> uneDemande = service.journal(" credit-1 ");
		assertEquals(1, uneDemande.size());
		assertEquals(new LigneJournal("c-1", "credit-1", CasBanqueDeFrance.INCIDENT,
				ResultatBanqueDeFrance.INCIDENT_DE_PAIEMENT, true, OffsetDateTime.now(HORLOGE)), uneDemande.get(0));
		assertEquals(2, service.journal(null).size());
		assertEquals(2, service.journal(" ").size());
	}

	@Test
	void demandeIncompleteRefusee() {
		assertRefus(null);
		assertRefus(new Consultation(" ", "N", "P", LocalDate.of(1990, 1, 1), null));
		assertRefus(new Consultation("d", null, "P", LocalDate.of(1990, 1, 1), null));
		assertRefus(new Consultation("d", "N", "", LocalDate.of(1990, 1, 1), null));
		assertRefus(new Consultation("d", "N", "P", null, null));
		assertTrue(traces.isEmpty());
	}

	private void assertRefus(Consultation demande) {
		ResponseStatusException refus = assertThrows(ResponseStatusException.class, () -> service.consulter(demande));
		assertEquals(HttpStatus.BAD_REQUEST, refus.getStatusCode());
	}

	@Test
	void controleurDelegueAuService() {
		BanqueDeFranceService mockService = mock(BanqueDeFranceService.class);
		ReponseBanqueDeFrance reponse = mock(ReponseBanqueDeFrance.class);
		List<LigneJournal> journal = List.of();
		Consultation demande = personne(null);
		when(mockService.consulter(demande)).thenReturn(reponse);
		when(mockService.journal("credit-1")).thenReturn(journal);
		BanqueDeFranceController controleur = new BanqueDeFranceController(mockService);
		assertSame(reponse, controleur.consulter(demande));
		assertSame(journal, controleur.journal("credit-1"));
	}

}
