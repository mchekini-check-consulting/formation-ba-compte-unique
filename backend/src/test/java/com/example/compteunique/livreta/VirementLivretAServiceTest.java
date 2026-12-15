package com.example.compteunique.livreta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Iban;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.livreta.LivretAController.Refus;
import com.example.compteunique.livreta.VirementLivretAService.Preparation;
import com.example.compteunique.livreta.VirementLivretAService.Virement;

// CU-41 (US-30) : virement exceptionnel du compte courant vers le Livret A, confirmé par code SMS.
class VirementLivretAServiceTest {

	/** Mercredi 2 décembre 2026, 10 h (UTC), 11 h à Paris. */
	private static final OffsetDateTime MAINTENANT = OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC);
	private static final String JETON = "jeton";
	private static final String CODE = "123456";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final long LIVRET_ID = 5L;

	private final CompteService comptes = mock(CompteService.class);
	private final CompteRepository comptesVerrouilles = mock(CompteRepository.class);
	private final MouvementRepository mouvements = mock(MouvementRepository.class);
	private final LivretARepository livrets = mock(LivretARepository.class);
	private final VirementLivretARepository virements = mock(VirementLivretARepository.class);
	private final CodesSms codes = mock(CodesSms.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final VirementLivretAService service = new VirementLivretAService(comptes, comptesVerrouilles, mouvements,
			livrets, virements, codes, dateMetier);
	private final VirementLivretAController controleur = new VirementLivretAController(service);
	private final Compte compte = new Compte(7L, CLIENTE, Iban.de("99000000001"), 3L, MAINTENANT.minusDays(30));
	private LivretA livret;

	@BeforeEach
	void clienteAvecLivretA() {
		compte.crediter(100_000L, MAINTENANT.minusDays(1));
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(comptesVerrouilles.verrouiller(compte.getId())).thenReturn(Optional.of(compte));
		livret = livret(50_000L);
		when(livrets.findByCustomerId(CLIENTE)).thenAnswer(i -> Optional.of(livret));
		maintenant(MAINTENANT);
		when(virements.save(any())).thenAnswer(i -> {
			VirementLivretA virement = i.getArgument(0);
			ReflectionTestUtils.setField(virement, "id", 9L);
			return virement;
		});
		when(codes.envoyer(eq(compte), any())).thenReturn(CodesSms.hacher(CODE));
	}

	private static LivretA livret(long soldeCentimes) {
		DemandeLivretA demande = new DemandeLivretA(7L, CLIENTE, true, MAINTENANT.minusMonths(2));
		LivretA livret = new LivretA("LA-0000ABCD", demande, 3L, soldeCentimes, MAINTENANT.minusMonths(2));
		ReflectionTestUtils.setField(livret, "id", LIVRET_ID);
		return livret;
	}

	private void maintenant(OffsetDateTime instant) {
		when(dateMetier.maintenant()).thenReturn(instant.atZoneSameInstant(DateMetier.PARIS));
	}

	/** Virement demandé (code « 123456 » envoyé), retrouvé ensuite par son id. */
	private VirementLivretA demande(String montant) {
		Virement vue = service.demander(JETON, montant);
		ArgumentCaptor<VirementLivretA> enregistre = ArgumentCaptor.forClass(VirementLivretA.class);
		verify(virements).save(enregistre.capture());
		VirementLivretA virement = enregistre.getValue();
		when(virements.findByIdAndLivretAId(vue.id(), LIVRET_ID)).thenReturn(Optional.of(virement));
		return virement;
	}

	private static void assertRefus(HttpStatus statut, String message, Runnable action) {
		DemandeRefusee refus = assertThrows(DemandeRefusee.class, action::run);
		assertEquals(statut, refus.getStatut());
		assertEquals(message, refus.getMessage());
	}

	private void rienDebite() {
		assertEquals(100_000L, compte.getSoldeCentimes());
		assertEquals(50_000L, livret.getSoldeCentimes());
		verify(mouvements, never()).save(any());
	}

	// Compte courant proposé par défaut avec son solde disponible, et montant encore versable.
	@Test
	void preparation() {
		Preparation preparation = controleur.preparer(JETON);
		assertEquals(compte.getIbanMasque(), preparation.compteDebite());
		assertEquals(100_000L, preparation.soldeDisponibleCentimes());
		assertEquals(2_295_000L - 50_000L, preparation.versableCentimes());
		assertEquals(1_000L, preparation.minimumCentimes());
		assertFalse(preparation.plafondAtteint());

		livret = livret(2_295_000L);
		assertTrue(service.preparer(JETON).plafondAtteint());
	}

	// Montant valide : virement en attente, code envoyé par SMS (texte avec le montant), nouveau solde prévu.
	@Test
	@SuppressWarnings("unchecked")
	void virementDemandeCodeEnvoye() {
		ArgumentCaptor<UnaryOperator<String>> texte = ArgumentCaptor.forClass(UnaryOperator.class);
		when(codes.envoyer(eq(compte), texte.capture())).thenReturn("empreinte");
		Virement vue = controleur.demander(JETON, new VirementLivretAController.Montant("150,50"));
		assertEquals(9L, vue.id());
		assertEquals(VirementLivretA.EN_ATTENTE, vue.statut());
		assertEquals(15_050L, vue.montantCentimes());
		assertEquals(65_050L, vue.nouveauSoldeCentimes());
		assertEquals(compte.getIbanMasque(), vue.compteDebite());
		assertEquals(MAINTENANT.toInstant(), vue.codeEnvoyeLe().toInstant());
		assertNull(vue.effectueLe());
		assertEquals(VirementLivretAService.TEXTE_SMS.formatted("150,50 €", "654321"), texte.getValue().apply("654321"));
		rienDebite();
	}

	// Un virement encore en attente est remplacé par le nouveau.
	@Test
	void nouveauVirementRemplaceLAncien() {
		VirementLivretA ancien = new VirementLivretA(livret, compte.getId(), 2_000L, MAINTENANT.minusMinutes(2));
		when(virements.findByLivretAIdAndStatut(LIVRET_ID, VirementLivretA.EN_ATTENTE)).thenReturn(List.of(ancien));
		service.demander(JETON, "30");
		assertEquals(VirementLivretA.ANNULE, ancien.getStatut());
	}

	// Montant : minimum 10 €, non numérique ou négatif, plafond (montant encore versable indiqué), solde insuffisant.
	@Test
	void montantsRefuses() {
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.MINIMUM, () -> service.demander(JETON, "9,99"));
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.MONTANT_INVALIDE, () -> service.demander(JETON, "abc"));
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.MONTANT_INVALIDE, () -> service.demander(JETON, "-50"));
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.MONTANT_INVALIDE, () -> service.demander(JETON, "10,555"));
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.MONTANT_INVALIDE, () -> service.demander(JETON, null));
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.MONTANT_INVALIDE,
				() -> controleur.demander(JETON, null));
		assertEquals(1_000_050L, VirementLivretAService.centimes("10 000,50"));

		livret = livret(2_290_000L);
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.PLAFOND.formatted("50,00 €"),
				() -> service.demander(JETON, "50,01"));
		livret = livret(2_295_000L);
		assertRefus(HttpStatus.CONFLICT, VirementLivretAService.PLAFOND_ATTEINT, () -> service.demander(JETON, "10"));

		livret = livret(50_000L);
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.SOLDE_INSUFFISANT,
				() -> service.demander(JETON, "1000,01"));
		verifyNoInteractions(codes);
		verify(virements, never()).save(any());
	}

	// Bon code dans les 5 minutes : compte courant débité, Livret A crédité immédiatement, récapitulatif.
	@Test
	void virementEffectue() {
		VirementLivretA virement = demande("150,50");
		OffsetDateTime confirmeLe = MAINTENANT.plusMinutes(2);
		maintenant(confirmeLe);
		Virement recap = controleur.confirmer(JETON, 9L, new VirementLivretAController.Code(CODE));

		assertEquals(VirementLivretA.EFFECTUE, recap.statut());
		assertEquals(15_050L, recap.montantCentimes());
		assertEquals(compte.getIbanMasque(), recap.compteDebite());
		assertEquals(confirmeLe.toInstant(), recap.effectueLe().toInstant());
		assertEquals(65_050L, recap.nouveauSoldeCentimes());
		// Crédité le 2 décembre : rapporte à partir du 16 décembre.
		assertEquals(LocalDate.of(2026, 12, 16), recap.interetsAPartirDu());
		assertEquals("Ce versement rapporte des intérêts à partir du 16 décembre 2026.", recap.information());

		assertEquals(100_000L - 15_050L, compte.getSoldeCentimes());
		assertEquals(65_050L, livret.getSoldeCentimes());
		assertEquals(confirmeLe.toInstant(), livret.getSoldeMisAJourLe().toInstant());
		assertNull(virement.getCodeHache());
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertEquals(15_050L, mouvement.getValue().getMontantCentimes());
		assertEquals(VirementLivretAService.LIBELLE_MOUVEMENT, mouvement.getValue().getLibelle());

		// Déjà effectué : plus en attente.
		assertRefus(HttpStatus.NOT_FOUND, VirementLivretAService.VIREMENT_INTROUVABLE,
				() -> service.confirmer(JETON, 9L, CODE));
	}

	// Code faux, expiré, puis nouveau code ; 3e code faux : virement annulé et blocage de 30 minutes.
	@Test
	void codesFauxExpireEtBlocage() {
		VirementLivretA virement = demande("100");
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.CODE_INCORRECT,
				() -> service.confirmer(JETON, 9L, "000000"));
		maintenant(MAINTENANT.plusMinutes(6));
		assertRefus(HttpStatus.GONE, VirementLivretAService.CODE_EXPIRE, () -> service.confirmer(JETON, 9L, CODE));
		assertRefus(HttpStatus.GONE, VirementLivretAService.CODE_EXPIRE, () -> service.confirmer(JETON, 9L, CODE));
		rienDebite();

		Virement relance = controleur.nouveauCode(JETON, 9L);
		assertEquals(MAINTENANT.plusMinutes(6).toInstant(), relance.codeEnvoyeLe().toInstant());
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.CODE_INCORRECT,
				() -> service.confirmer(JETON, 9L, "000000"));
		// 11 h 06 à Paris + 30 minutes.
		assertRefus(HttpStatus.LOCKED, VirementLivretAService.BLOQUE.formatted("11 h 36"),
				() -> service.confirmer(JETON, 9L, "000001"));
		assertEquals(VirementLivretA.ANNULE, virement.getStatut());
		assertEquals(3, virement.getCodesFaux());
		rienDebite();

		// Pendant le blocage : ni nouveau virement, ni nouveau code, ni confirmation.
		when(virements.findFirstByLivretAIdAndBloqueJusquAuAfterOrderByBloqueJusquAuDesc(eq(LIVRET_ID), any()))
				.thenReturn(Optional.of(virement));
		String bloque = VirementLivretAService.BLOQUE.formatted("11 h 36");
		assertRefus(HttpStatus.LOCKED, bloque, () -> service.demander(JETON, "50"));
		assertRefus(HttpStatus.LOCKED, bloque, () -> service.nouveauCode(JETON, 9L));
		assertRefus(HttpStatus.LOCKED, bloque, () -> service.confirmer(JETON, 9L, CODE));
	}

	// Solde devenu insuffisant entre la demande et le code : rien n'est débité, le virement est annulé.
	@Test
	void soldeDevenuInsuffisant() {
		VirementLivretA virement = demande("500");
		compte.debiter(60_000L, MAINTENANT);
		assertRefus(HttpStatus.BAD_REQUEST, VirementLivretAService.SOLDE_INSUFFISANT,
				() -> service.confirmer(JETON, 9L, CODE));
		assertEquals(40_000L, compte.getSoldeCentimes());
		assertEquals(50_000L, livret.getSoldeCentimes());
		assertEquals(VirementLivretA.ANNULE, virement.getStatut());
	}

	// Virement inconnu ou d'un autre Livret A ; sans Livret A ; compte courant clôturé.
	@Test
	void refusGeneraux() {
		assertRefus(HttpStatus.NOT_FOUND, VirementLivretAService.VIREMENT_INTROUVABLE,
				() -> service.confirmer(JETON, 42L, CODE));
		assertRefus(HttpStatus.NOT_FOUND, VirementLivretAService.VIREMENT_INTROUVABLE,
				() -> service.nouveauCode(JETON, 42L));

		when(livrets.findByCustomerId(CLIENTE)).thenReturn(Optional.empty());
		assertRefus(HttpStatus.NOT_FOUND, VirementLivretAService.SANS_LIVRET_A, () -> service.preparer(JETON));

		ReflectionTestUtils.setField(compte, "statut", Compte.CLOTURE);
		DemandeRefusee refus = assertThrows(DemandeRefusee.class, () -> service.demander(JETON, "50"));
		ResponseEntity<Refus> reponse = controleur.refus(refus);
		assertEquals(HttpStatus.CONFLICT, reponse.getStatusCode());
		assertEquals(VirementLivretAService.COMPTE_FERME, reponse.getBody().message());
		assertTrue(reponse.getBody().termine());
		verifyNoInteractions(codes);
	}

	// Virement en attente sans code (expiré) : il faut en demander un nouveau.
	@Test
	void sansCode() {
		VirementLivretA virement = demande("50");
		virement.codeExpire();
		assertRefus(HttpStatus.GONE, VirementLivretAService.CODE_EXPIRE, () -> service.confirmer(JETON, 9L, CODE));
	}

	@Test
	void premierDuMois() {
		assertEquals("1er janvier 2027", VirementLivretAService.jour(LocalDate.of(2027, 1, 1)));
		assertEquals("16 décembre 2026", VirementLivretAService.jour(LocalDate.of(2026, 12, 16)));
	}

}
