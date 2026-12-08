package com.example.compteunique.livreta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Iban;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;

// CU-34 : signature de la convention du Livret A par code SMS, débit du versement initial et ouverture du livret.
class SignatureLivretAServiceTest {

	/** Mercredi 2 décembre 2026, 10 h (UTC). */
	private static final OffsetDateTime MAINTENANT = OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC);
	private static final String JETON = "jeton";
	private static final String CODE = "123456";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final long VERSEMENT = 15_050L;

	private final CompteService comptes = mock(CompteService.class);
	private final CompteRepository comptesVerrouilles = mock(CompteRepository.class);
	private final MouvementRepository mouvements = mock(MouvementRepository.class);
	private final DemandeLivretARepository demandes = mock(DemandeLivretARepository.class);
	private final LivretARepository livrets = mock(LivretARepository.class);
	private final CodesSms codes = mock(CodesSms.class);
	private final MesDocuments documents = mock(MesDocuments.class);
	private final Compte compte = new Compte(7L, CLIENTE, Iban.de("99000000001"), 3L, MAINTENANT.minusDays(30));
	private DemandeLivretA demande;

	private SignatureLivretAService service(OffsetDateTime maintenant) {
		return new SignatureLivretAService(comptes, comptesVerrouilles, mouvements, demandes, livrets, codes, documents,
				Clock.fixed(maintenant.toInstant(), ZoneOffset.UTC));
	}

	private final SignatureLivretAService service = service(MAINTENANT);

	@BeforeEach
	void versementChoisi() {
		compte.crediter(100_000L, MAINTENANT.minusDays(1));
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(comptesVerrouilles.verrouiller(compte.getId())).thenReturn(Optional.of(compte));
		demande = new DemandeLivretA(7L, CLIENTE, true, MAINTENANT.minusDays(1));
		demande.recevoirReponse("i", ReponseFiscale.AUCUN_LIVRET_A, MAINTENANT.minusDays(1));
		demande.choisirVersementInitial(VERSEMENT, compte.getId(), MAINTENANT.minusHours(1));
		when(demandes.findByReferenceAndCustomerId(demande.getReference(), CLIENTE)).thenReturn(Optional.of(demande));
	}

	/** Code « 123456 » envoyé à l'instant donné (empreinte réelle, comme CodesSms). */
	private void codeEnvoye(OffsetDateTime le) {
		demande.codeEnvoye(CodesSms.hacher(CODE), le);
	}

	private static void assertRefus(HttpStatus statut, String message, Runnable action) {
		DemandeRefusee refus = assertThrows(DemandeRefusee.class, action::run);
		assertEquals(statut, refus.getStatut());
		assertEquals(message, refus.getMessage());
	}

	private void rienDebite() {
		assertEquals(100_000L, compte.getSoldeCentimes());
		verify(mouvements, never()).save(any());
		verify(livrets, never()).save(any());
		verify(documents, never()).conserver(any(), any());
	}

	// Demande de code : SMS envoyé au mobile du dossier, seule l'empreinte est gardée avec l'heure d'envoi.
	@Test
	@SuppressWarnings("unchecked")
	void codeEnvoyeParSms() {
		ArgumentCaptor<UnaryOperator<String>> texte = ArgumentCaptor.forClass(UnaryOperator.class);
		when(codes.envoyer(eq(compte), texte.capture())).thenReturn("empreinte");
		assertSame(demande, service.envoyerCode(JETON, demande.getReference()));
		assertEquals("empreinte", demande.getCodeHache());
		assertEquals(MAINTENANT, demande.getCodeEnvoyeLe());
		assertEquals(SignatureLivretAService.TEXTE_SMS.formatted("654321"), texte.getValue().apply("654321"));
	}

	// CU-297 critère 8 : compte courant clôturé, ni code envoyé ni signature (rien n'est débité).
	@Test
	void compteClotureRefuse() {
		org.springframework.test.util.ReflectionTestUtils.setField(compte, "statut", Compte.CLOTURE);
		String reference = demande.getReference();
		assertEquals(LivretAService.COMPTE_CLOTURE,
				assertThrows(DemandeRefusee.class, () -> service.envoyerCode(JETON, reference)).getMessage());
		assertEquals(LivretAService.COMPTE_CLOTURE,
				assertThrows(DemandeRefusee.class, () -> service.signer(JETON, reference, "123456")).getMessage());
		org.mockito.Mockito.verifyNoInteractions(codes, livrets, documents);
	}

	// Code correct : versement débité du compte courant, mouvement enregistré, Livret A créé, demande signée.
	@Test
	void codeCorrectOuvreLeLivretA() {
		codeEnvoye(MAINTENANT.minusMinutes(2));
		assertSame(demande, service.signer(JETON, demande.getReference(), CODE));

		assertEquals(100_000L - VERSEMENT, compte.getSoldeCentimes());
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertEquals(VERSEMENT, mouvement.getValue().getMontantCentimes());
		assertEquals(SignatureLivretAService.LIBELLE_MOUVEMENT, mouvement.getValue().getLibelle());

		ArgumentCaptor<LivretA> livret = ArgumentCaptor.forClass(LivretA.class);
		verify(livrets).save(livret.capture());
		assertTrue(livret.getValue().getNumero().matches("LA-[0-9A-F]{8}"));
		assertEquals(mouvement.getValue().getBeneficiaire(), SignatureLivretAService.NOM_LIVRET + livret.getValue().getNumero());
		assertEquals(VERSEMENT, livret.getValue().getSoldeCentimes());
		assertEquals(CLIENTE, livret.getValue().getCustomerId());
		assertEquals(compte.getId(), livret.getValue().getCompteDebitId());
		assertEquals(ConventionLivretA.VERSION, livret.getValue().getConventionVersion());
		assertEquals(ConventionLivretA.EMPREINTE, livret.getValue().getConventionEmpreinte());
		assertEquals(MAINTENANT, livret.getValue().getOuvertLe());

		assertEquals(StatutDemandeLivretA.SIGNEE, demande.getStatut());
		assertEquals(MAINTENANT, demande.getSigneeLe());
		assertNull(demande.getCodeHache());

		// Copie de la convention signée conservée dans « Mes documents ».
		ArgumentCaptor<NouveauDocument> copie = ArgumentCaptor.forClass(NouveauDocument.class);
		verify(documents).conserver(eq(CLIENTE), copie.capture());
		assertEquals(TypeDocument.CONVENTION_LIVRET_A, copie.getValue().type());
		assertEquals(ConventionLivretA.TITRE, copie.getValue().titre());
		assertEquals(ConventionLivretA.VERSION, copie.getValue().version());
		assertEquals(MAINTENANT, copie.getValue().signeLe());
		assertEquals(ConventionLivretA.copieSignee(livret.getValue().getNumero(), VERSEMENT,
				demande.getAttestationLe(), MAINTENANT), copie.getValue().contenu());
	}

	// Code erroné : refusé, compté, rien n'est débité ; la cliente peut réessayer.
	@Test
	void codeIncorrectRefuseSansDebit() {
		codeEnvoye(MAINTENANT.minusMinutes(1));
		assertRefus(HttpStatus.BAD_REQUEST, SignatureLivretAService.CODE_INCORRECT,
				() -> service.signer(JETON, demande.getReference(), "000000"));
		assertEquals(1, demande.getCodesFaux());
		assertNotNull(demande.getCodeHache());
		assertEquals(StatutDemandeLivretA.OUVERTURE_VALIDEE, demande.getStatut());
		rienDebite();
	}

	// Code de plus de 5 minutes : expiré, un nouveau code est à demander.
	@Test
	void codeExpire() {
		codeEnvoye(MAINTENANT.minusMinutes(6));
		assertRefus(HttpStatus.GONE, SignatureLivretAService.CODE_EXPIRE,
				() -> service.signer(JETON, demande.getReference(), CODE));
		assertNull(demande.getCodeHache());
		rienDebite();
	}

	// 3e code erroné : signature bloquée 30 minutes (heure de Paris affichée), y compris pour un nouveau code.
	@Test
	void troisiemeCodeFauxBloqueTrenteMinutes() {
		codeEnvoye(MAINTENANT.minusMinutes(1));
		demande.codeFaux();
		demande.codeFaux();
		String message = SignatureLivretAService.BLOQUEE.formatted("11 h 30");
		assertRefus(HttpStatus.LOCKED, message, () -> service.signer(JETON, demande.getReference(), "000000"));
		assertEquals(MAINTENANT.plus(SignatureLivretAService.BLOCAGE), demande.getBloqueeJusquAu());
		assertRefus(HttpStatus.LOCKED, message, () -> service.envoyerCode(JETON, demande.getReference()));
		assertRefus(HttpStatus.LOCKED, message, () -> service.signer(JETON, demande.getReference(), CODE));
		verify(codes, never()).envoyer(any(), any());
		rienDebite();
	}

	// Blocage terminé : un nouveau code remet le compteur à zéro.
	@Test
	void apresLeBlocageUnNouveauCodeEstPossible() {
		demande.bloquer(MAINTENANT.minusMinutes(31), SignatureLivretAService.BLOCAGE);
		when(codes.envoyer(eq(compte), any())).thenReturn("empreinte");
		service.envoyerCode(JETON, demande.getReference());
		assertNull(demande.getBloqueeJusquAu());
		assertEquals(0, demande.getCodesFaux());
	}

	// Signer sans avoir demandé de code.
	@Test
	void sansCodeDemande() {
		assertRefus(HttpStatus.CONFLICT, SignatureLivretAService.CODE_REQUIS,
				() -> service.signer(JETON, demande.getReference(), CODE));
		rienDebite();
	}

	// Solde devenu insuffisant entre le choix du montant et la signature : ni débit ni Livret A.
	@Test
	void soldeDevenuInsuffisant() {
		compte.debiter(90_000L, MAINTENANT.minusMinutes(5));
		codeEnvoye(MAINTENANT.minusMinutes(1));
		assertRefus(HttpStatus.CONFLICT, SignatureLivretAService.SOLDE_INSUFFISANT,
				() -> service.signer(JETON, demande.getReference(), CODE));
		assertEquals(10_000L, compte.getSoldeCentimes());
		verify(mouvements, never()).save(any());
		verify(livrets, never()).save(any());
		verify(documents, never()).conserver(any(), any());
		assertEquals(StatutDemandeLivretA.OUVERTURE_VALIDEE, demande.getStatut());
	}

	// Pas encore à l'étape : versement initial non choisi, ou convention déjà signée.
	@Test
	void horsEtape() {
		DemandeLivretA sansVersement = new DemandeLivretA(7L, CLIENTE, true, MAINTENANT);
		sansVersement.recevoirReponse("i", ReponseFiscale.AUCUN_LIVRET_A, MAINTENANT);
		when(demandes.findByReferenceAndCustomerId(sansVersement.getReference(), CLIENTE))
				.thenReturn(Optional.of(sansVersement));
		assertRefus(HttpStatus.CONFLICT, SignatureLivretAService.HORS_ETAPE,
				() -> service.envoyerCode(JETON, sansVersement.getReference()));

		demande.signer(MAINTENANT.minusMinutes(1));
		assertRefus(HttpStatus.CONFLICT, SignatureLivretAService.HORS_ETAPE,
				() -> service.signer(JETON, demande.getReference(), CODE));
	}

	// Demande d'une autre cliente, ou inconnue.
	@Test
	void demandeIntrouvable() {
		assertRefus(HttpStatus.NOT_FOUND, LivretAService.DEMANDE_INTROUVABLE,
				() -> service.envoyerCode(JETON, "inconnue"));
	}

	// Compte courant introuvable au moment du verrouillage.
	@Test
	void compteIntrouvable() {
		when(comptesVerrouilles.verrouiller(compte.getId())).thenReturn(Optional.empty());
		assertThrows(CompteInaccessibleException.class, () -> service.signer(JETON, demande.getReference(), CODE));
	}

	@Test
	void numeroDuLivretA() {
		assertTrue(SignatureLivretAService.numero().matches("LA-[0-9A-F]{8}"));
	}

}
