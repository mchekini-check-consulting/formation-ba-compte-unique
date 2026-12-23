package com.example.compteunique.dossier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.example.compteunique.conformite.ServiceSanctions;
import com.example.compteunique.conformite.ServiceSanctions.Resultat;
import com.example.compteunique.dossier.Categories.ResultatControle;
import com.example.compteunique.dossier.Categories.StatutDossier;
import com.example.compteunique.dossier.DossierController.DemandeControles;
import com.example.compteunique.dossier.DossierController.DemandeVerification;
import com.example.compteunique.dossier.OuvertureRefuseeException.EtapeReprise;
import com.example.compteunique.dossier.PartenaireIdentification.Reponse;
import com.example.compteunique.dossier.ReprisesDossier.ReponseReprise;
import com.example.compteunique.securite.JournalSecurite;

// CU-573 : règles de la reprise (les scénarios complets, avec une vraie base, sont dans RepriseDossierIT).
class ReprisesDossierTest {

	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneId.of("Europe/Paris"));
	private static final OffsetDateTime MAINTENANT = OffsetDateTime.now(HORLOGE);

	private final RepriseDossierRepository reprises = mock(RepriseDossierRepository.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final SignatureEnCours signatures = mock(SignatureEnCours.class);
	private final ServiceSanctions sanctions = mock(ServiceSanctions.class);
	private final PartenaireIdentification partenaire = mock(PartenaireIdentification.class);
	private final JournalSecurite journal = mock(JournalSecurite.class);
	private final DossierController routes = new DossierController(mock(DossierService.class),
			new ReprisesDossier(reprises, dossiers, mock(ControleDoublon.class), signatures, sanctions, partenaire,
					journal, new TransactionTemplate(mock(PlatformTransactionManager.class)), HORLOGE),
			"");

	private final Dossier dossier = ExempleDossier.pretASigner("origine", ResultatControle.OK);
	private final RepriseDossier reprise = new RepriseDossier(ExempleDossier.ID, ExempleIdentite.identite(), MAINTENANT);
	private final String reference = reprise.getReference();

	@BeforeEach
	void repriseValable() {
		when(reprises.findByReferenceAndCreeeLeAfter(reference, MAINTENANT.minusHours(24)))
				.thenReturn(Optional.of(reprise));
		when(dossiers.verrouiller(ExempleDossier.ID)).thenReturn(Optional.of(dossier));
	}

	private ReponseReprise controler(Resultat resultat) {
		when(sanctions.interroger(any())).thenReturn(resultat);
		return routes.controlerReprise(reference, new DemandeControles(null));
	}

	private ReponseReprise piece(String suite) {
		when(partenaire.verifierPiece(any(), any(), any())).thenReturn(new Reponse(suite, "motif", "message", null));
		return routes.verifierPiece(reference, new DemandeVerification("P"));
	}

	private ReponseReprise selfie(String suite) {
		when(partenaire.verifierSelfie(any(), any())).thenReturn(new Reponse(suite, null, "message", null));
		return routes.verifierSelfie(reference, new DemandeVerification("S"));
	}

	@Test
	void leDossierNeChangeQuApresLeSelfie() {
		when(signatures.signatureEnCours(ExempleDossier.ID)).thenReturn(true);
		assertThat(controler(Resultat.AUCUNE_CORRESPONDANCE).suite()).isEqualTo("POURSUIVRE");
		assertThat(piece("POURSUIVRE").etape()).isNull();
		assertThat(dossier.getReference()).isEqualTo("origine");

		assertThat(selfie("POURSUIVRE").etape()).isEqualTo(EtapeReprise.SIGNATURE);
		assertThat(dossier.getReference()).isEqualTo(reference);
		assertThat(dossier.estPretASigner()).isTrue();
		verify(signatures).invaliderCode(ExempleDossier.ID);
		verify(reprises).effacerCellesDuDossier(ExempleDossier.ID);
	}

	@Test
	void unePieceARefaireGardeLaRepriseEtSonMessage() {
		controler(Resultat.AUCUNE_CORRESPONDANCE);
		ReponseReprise reponse = piece("REPRENDRE");
		assertThat(reponse.message()).isEqualTo("message");
		assertThat(reponse.motif()).isEqualTo("motif");
		verify(reprises, never()).effacer(any());
		assertThat(piece("ANNULER").message()).isEqualTo(ReprisesDossier.NON_ABOUTIE);
		verify(reprises).effacer(reference);
		verify(journal).enregistrer(any());
	}

	@Test
	void sanctionPositiveSurLaMemeIdentiteAnnuleLeDossier() {
		ReponseReprise reponse = controler(Resultat.CORRESPONDANCE_PEP);
		assertThat(reponse.dossierAnnule()).isTrue();
		assertThat(reponse.controles()).isEqualTo(new ControlesRequete(ResultatControle.OK, ResultatControle.NOK));
		assertThat(dossier.getStatut()).isEqualTo(StatutDossier.ANNULE);
	}

	@Test
	void sanctionPositiveApresLaSignatureNeChangePasLeDossier() {
		dossier.conventionSignee(MAINTENANT);
		assertThat(controler(Resultat.CORRESPONDANCE_SANCTIONS).dossierAnnule()).isFalse();
		assertThat(dossier.getStatut()).isEqualTo(StatutDossier.CONVENTION_SIGNEE);
	}

	@Test
	void repriseInconnueDossierTermineOuServiceSansReponse() {
		assertThatThrownBy(() -> routes.controlerReprise("inconnue", new DemandeControles(null)))
				.isInstanceOfSatisfying(ResponseStatusException.class,
						e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
		dossier.compteOuvert();
		assertThatThrownBy(() -> controler(Resultat.AUCUNE_CORRESPONDANCE)).isInstanceOf(ResponseStatusException.class);
		assertThat(routes.sansReponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
	}

	@Test
	void purgeDesReprisesDePlusDe24Heures() {
		when(reprises.effacerAvant(MAINTENANT.minusHours(24))).thenReturn(3);
		assertThat(new ReprisesDossier(reprises, dossiers, null, signatures, sanctions, partenaire, journal, null, HORLOGE)
				.effacerLesAnciennes()).isEqualTo(3);
	}

}
