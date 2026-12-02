package com.example.compteunique.livreta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.livreta.LivretAController.Refus;
import com.example.compteunique.livreta.SignatureLivretAController.CodeSignature;
import com.example.compteunique.livreta.SignatureLivretAController.ConventionVue;

// CU-34 : routes de signature de la convention du Livret A et refus affichés à la cliente.
class SignatureLivretAControllerTest {

	private static final OffsetDateTime MAINTENANT = OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC);

	private final SignatureLivretAService signatures = mock(SignatureLivretAService.class);
	private final LivretAService demandes = mock(LivretAService.class);
	private final SignatureLivretAController controleur = new SignatureLivretAController(signatures, demandes);

	private static DemandeLivretA versementChoisi() {
		DemandeLivretA demande = new DemandeLivretA(7L, UUID.randomUUID(), true, MAINTENANT);
		demande.recevoirReponse("i", ReponseFiscale.AUCUN_LIVRET_A, MAINTENANT);
		demande.choisirVersementInitial(15_050L, 42L, MAINTENANT);
		return demande;
	}

	@Test
	void conventionPresenteeALaSignature() {
		ConventionVue convention = controleur.convention();
		assertEquals(ConventionLivretA.VERSION, convention.version());
		assertEquals(ConventionLivretA.TEXTE, convention.texte());
	}

	@Test
	void codeEnvoye() {
		DemandeLivretA demande = versementChoisi();
		demande.codeEnvoye("empreinte", MAINTENANT);
		when(signatures.envoyerCode("j", "ref")).thenReturn(demande);
		when(demandes.suivi(demande)).thenReturn(new LivretAService.Suivi(demande, null));
		DemandeLivretAVue vue = controleur.envoyerCode("j", "ref");
		assertEquals(MAINTENANT, vue.signature().codeEnvoyeLe());
		assertNull(vue.livret());
	}

	@Test
	void conventionSigneeLivretAOuvert() {
		DemandeLivretA demande = versementChoisi();
		demande.signer(MAINTENANT);
		LivretA livret = new LivretA("LA-ABCDEF12", demande, 42L, 15_050L, MAINTENANT);
		when(signatures.signer("j", "ref", "123456")).thenReturn(demande);
		when(demandes.suivi(demande)).thenReturn(new LivretAService.Suivi(demande, null, null, livret));
		DemandeLivretAVue vue = controleur.signer("j", "ref", new CodeSignature("123456"));
		assertEquals(StatutDemandeLivretA.SIGNEE, vue.statut());
		assertEquals(MAINTENANT, vue.signature().signeeLe());
		assertNotNull(vue.livret());
		assertEquals("LA-ABCDEF12", vue.livret().numero());
		assertEquals(15_050L, vue.livret().soldeCentimes());
		assertEquals(DemandeLivretAVue.SIGNEE.formatted("LA-ABCDEF12", "150,50 €"), vue.message());
	}

	@Test
	void demandeSigneeSansLivretTrouve() {
		DemandeLivretA demande = versementChoisi();
		demande.signer(MAINTENANT);
		assertEquals(DemandeLivretAVue.SIGNEE_SANS_DETAIL,
				DemandeLivretAVue.de(new LivretAService.Suivi(demande, null)).message());
	}

	@Test
	void refusAvecLeMessageAfficheALaCliente() {
		when(signatures.signer("j", "ref", null))
				.thenThrow(new DemandeRefusee(HttpStatus.CONFLICT, SignatureLivretAService.CODE_REQUIS));
		ResponseEntity<Refus> refus = controleur
				.refus(assertThrows(DemandeRefusee.class, () -> controleur.signer("j", "ref", null)));
		assertEquals(HttpStatus.CONFLICT, refus.getStatusCode());
		assertEquals(SignatureLivretAService.CODE_REQUIS, refus.getBody().message());
	}

}
