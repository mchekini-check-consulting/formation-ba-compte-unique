package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-369 : critères d'acceptation de la signature de l'offre de prêt par code SMS.
class SignatureOffrePretTest {

	private static final String JETON = "jeton";
	private static final String CODE = "123456";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final long SIMULATION = 41L;
	/** 17 décembre 2026, 15 h 42 à Paris. */
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 17, 15, 42, 0, 0, DateMetier.PARIS);

	private final CompteService comptes = mock(CompteService.class);
	private final DemandeCreditRepository demandes = mock(DemandeCreditRepository.class);
	private final OffrePretRepository depot = mock(OffrePretRepository.class);
	private final TauxUsureStub usure = new TauxUsureStub();
	private final MesDocuments documents = mock(MesDocuments.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final CodesSms codes = mock(CodesSms.class);
	private final Compte compte = mock(Compte.class);
	private final OffresPret offres = new OffresPret(depot, usure.taux, mock(MesDocuments.class), dateMetier);
	private final SignatureOffrePret signature = new SignatureOffrePret(comptes, demandes, depot, offres, codes,
			documents, dateMetier, fonctionnalites);
	private final DemandeCreditController controleur = new DemandeCreditController(
			mock(DemandeCreditCliente.class), signature);
	private OffrePret offre;

	/** Taux d'usure de 8 % : l'offre est envoyée. */
	private static final class TauxUsureStub {
		private final TauxUsure taux = mock(TauxUsure.class);

		TauxUsureStub() {
			when(taux.enVigueur()).thenReturn(new BigDecimal("8.00"));
		}
	}

	@BeforeEach
	void offreEnvoyee() {
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, true));
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.isActif()).thenReturn(true);
		maintenant(MAINTENANT);
		DemandeCredit demande = new DemandeCredit(CLIENTE, SIMULATION, new BigDecimal("10000.00"), 60,
				DemandeCredit.ACCEPTEE, null, MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(demande, "id", 7L);
		when(demandes.findBySimulationIdAndCustomerId(SIMULATION, CLIENTE)).thenReturn(Optional.of(demande));
		SimulationCredit simulation = new SimulationCredit(CLIENTE, new BigDecimal("10000.00"), 60,
				new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30")), new BigDecimal("193.51"),
				new BigDecimal("6.21"), new BigDecimal("1610.60"), null, MAINTENANT.minusDays(1).toOffsetDateTime());
		when(depot.findByDemandeId(7L)).thenReturn(Optional.empty());
		when(depot.save(any())).thenAnswer(appel -> appel.getArgument(0));
		maintenant(MAINTENANT.minusDays(1));
		offre = offres.preparer(demande, simulation);
		maintenant(MAINTENANT);
		when(depot.findByDemandeId(7L)).thenReturn(Optional.of(offre));
		when(codes.envoyer(eq(compte), any())).thenReturn(CodesSms.hacher(CODE));
	}

	private void maintenant(ZonedDateTime instant) {
		when(dateMetier.maintenant()).thenReturn(instant);
	}

	private static void assertRefus(HttpStatus statut, String message, Runnable action) {
		assertThatThrownBy(action::run).isInstanceOf(DemandeRefusee.class).hasMessage(message)
				.extracting(e -> ((DemandeRefusee) e).getStatut()).isEqualTo(statut);
	}

	@Test
	@DisplayName("Critère 1 : bon code dans les 5 minutes, offre acceptée, date enregistrée, copie signée")
	@SuppressWarnings("unchecked")
	void critere1() {
		ArgumentCaptor<UnaryOperator<String>> texte = ArgumentCaptor.forClass(UnaryOperator.class);
		when(codes.envoyer(eq(compte), texte.capture())).thenReturn(CodesSms.hacher(CODE));
		var enCours = controleur.envoyerCode(JETON, SIMULATION);
		assertThat(enCours.codeEnvoyeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(texte.getValue().apply("654321"))
				.isEqualTo("Hi-Tech Bank : votre code pour signer votre offre de prêt est 654321. Il est valable 5 minutes.");

		maintenant(MAINTENANT.plusMinutes(4));
		var acceptee = controleur.signer(JETON, SIMULATION, new DemandeCreditController.CodeSignature(CODE));

		assertThat(acceptee.statut()).isEqualTo("Acceptée");
		assertThat(acceptee.accepteeLe()).isEqualTo(MAINTENANT.plusMinutes(4).toOffsetDateTime());
		assertThat(acceptee.message()).isNull();
		assertThat(offre.getStatut()).isEqualTo(OffrePret.ACCEPTEE);
		assertThat(offre.getCodeHache()).isNull();
		ArgumentCaptor<NouveauDocument> copie = ArgumentCaptor.forClass(NouveauDocument.class);
		verify(documents).conserver(eq(CLIENTE), copie.capture());
		assertThat(copie.getValue().type()).isEqualTo(TypeDocument.OFFRE_PRET_ACCEPTEE);
		assertThat(copie.getValue().titre()).isEqualTo("Offre de prêt acceptée");
		assertThat(copie.getValue().contenu()).contains("TAEG : 6,21 %")
				.contains("Offre acceptée et signée électroniquement par code SMS le 17/12/2026 à 15:46.");

		// Déjà acceptée : ni nouveau code ni nouvelle signature.
		assertRefus(HttpStatus.CONFLICT, "Votre offre est déjà acceptée.", () -> signature.envoyerCode(JETON, SIMULATION));
		assertRefus(HttpStatus.CONFLICT, "Votre offre est déjà acceptée.", () -> signature.signer(JETON, SIMULATION, CODE));
	}

	@Test
	@DisplayName("Critère 2 : code reçu il y a plus de 5 minutes, « Code expiré, demandez-en un nouveau. »")
	void critere2() {
		signature.envoyerCode(JETON, SIMULATION);
		maintenant(MAINTENANT.plusMinutes(5).plusSeconds(1));
		assertRefus(HttpStatus.GONE, "Code expiré, demandez-en un nouveau.", () -> signature.signer(JETON, SIMULATION, CODE));
		assertThat(offre.getCodeHache()).isNull();
		assertRefus(HttpStatus.CONFLICT, "Demandez un code pour signer.", () -> signature.signer(JETON, SIMULATION, CODE));

		signature.envoyerCode(JETON, SIMULATION);
		assertThat(signature.signer(JETON, SIMULATION, CODE).statut()).isEqualTo("Acceptée");
	}

	@Test
	@DisplayName("Critère 3 : code erroné, acceptation refusée, un nouveau code peut être demandé")
	void critere3() {
		signature.envoyerCode(JETON, SIMULATION);
		assertRefus(HttpStatus.BAD_REQUEST, "Code incorrect : vérifiez-le ou demandez un nouveau code.",
				() -> signature.signer(JETON, SIMULATION, "000000"));
		assertThat(offre.getStatut()).isEqualTo(OffrePret.ENVOYEE);
		assertThat(offre.getCodesFaux()).isEqualTo(1);
		// Sans code saisi : code incorrect.
		assertRefus(HttpStatus.BAD_REQUEST, SignatureOffrePret.CODE_INCORRECT,
				() -> controleur.signer(JETON, SIMULATION, null));
		signature.envoyerCode(JETON, SIMULATION);
		assertThat(signature.signer(JETON, SIMULATION, CODE).statut()).isEqualTo("Acceptée");
	}

	@Test
	@DisplayName("Critère 4 : trois codes erronés, acceptation bloquée 30 minutes, puis possible à nouveau")
	void critere4() {
		signature.envoyerCode(JETON, SIMULATION);
		signature.envoyerCode(JETON, SIMULATION);
		assertRefus(HttpStatus.BAD_REQUEST, SignatureOffrePret.CODE_INCORRECT, () -> signature.signer(JETON, SIMULATION, "000000"));
		assertRefus(HttpStatus.BAD_REQUEST, SignatureOffrePret.CODE_INCORRECT, () -> signature.signer(JETON, SIMULATION, "000001"));
		String bloquee = "Trois codes erronés : la signature est bloquée jusqu'à 16 h 12.";
		assertRefus(HttpStatus.LOCKED, bloquee, () -> signature.signer(JETON, SIMULATION, "000002"));
		assertThat(offre.getBloqueeJusquAu()).isEqualTo(MAINTENANT.plusMinutes(30).toOffsetDateTime());
		assertThat(offre.getCodesFaux()).isEqualTo(3);

		maintenant(MAINTENANT.plusMinutes(29));
		assertRefus(HttpStatus.LOCKED, bloquee, () -> signature.signer(JETON, SIMULATION, CODE));
		assertRefus(HttpStatus.LOCKED, bloquee, () -> signature.envoyerCode(JETON, SIMULATION));

		maintenant(MAINTENANT.plusMinutes(30));
		signature.envoyerCode(JETON, SIMULATION);
		assertThat(offre.getCodesFaux()).isZero();
		assertThat(offre.getBloqueeJusquAu()).isNull();
		assertThat(signature.signer(JETON, SIMULATION, CODE).statut()).isEqualTo("Acceptée");
	}

	@Test
	@DisplayName("CU-368 critère 3 : offre expirée, la signature est refusée et une nouvelle demande est nécessaire")
	void offreExpiree() {
		maintenant(MAINTENANT.plusDays(15));
		String expiree = "Cette offre a expiré le 31/12/2026 : faites une nouvelle demande.";
		assertRefus(HttpStatus.CONFLICT, expiree, () -> signature.envoyerCode(JETON, SIMULATION));
		assertRefus(HttpStatus.CONFLICT, expiree, () -> signature.signer(JETON, SIMULATION, CODE));
		verifyNoInteractions(codes);
		verify(documents, never()).conserver(any(), any());
	}

	@Test
	@DisplayName("Offre bloquée (TAEG au-dessus du taux d'usure) ou absente : pas de signature")
	void offreBloqueeOuAbsente() {
		ReflectionTestUtils.setField(offre, "statut", OffrePret.BLOQUEE);
		assertRefus(HttpStatus.CONFLICT, OffresPret.EN_VERIFICATION, () -> signature.envoyerCode(JETON, SIMULATION));

		when(depot.findByDemandeId(7L)).thenReturn(Optional.empty());
		assertRefus(HttpStatus.NOT_FOUND, SignatureOffrePret.SANS_OFFRE, () -> signature.envoyerCode(JETON, SIMULATION));
		when(demandes.findBySimulationIdAndCustomerId(SIMULATION, CLIENTE)).thenReturn(Optional.empty());
		assertRefus(HttpStatus.NOT_FOUND, SignatureOffrePret.SANS_OFFRE, () -> signature.signer(JETON, SIMULATION, CODE));
		verifyNoInteractions(codes);
	}

	@Test
	@DisplayName("Compte courant clôturé ou interrupteur désactivé : refus")
	void refusGeneraux() {
		when(compte.isActif()).thenReturn(false);
		assertRefus(HttpStatus.CONFLICT, DemandeCreditCliente.COMPTE_FERME, () -> signature.envoyerCode(JETON, SIMULATION));
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, false));
		assertRefus(HttpStatus.CONFLICT, SimulateurCredit.INDISPONIBLE, () -> signature.signer(JETON, SIMULATION, CODE));
	}

}
