package com.example.compteunique.livreta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.livreta.LivretAController.Refus;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;

// CU-37 : « Mon Livret A » de la cliente connectée.
class MonLivretAServiceTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	/** Ouvert le 4 mars 2026 à 23 h 30 UTC, soit le 5 mars à Paris. */
	private static final OffsetDateTime OUVERT_LE = OffsetDateTime.of(2026, 3, 4, 23, 30, 0, 0, ZoneOffset.UTC);

	private final CompteService comptes = mock(CompteService.class);
	private final LivretARepository livrets = mock(LivretARepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Compte compte = mock(Compte.class);
	private final VirementLivretARepository virements = mock(VirementLivretARepository.class);
	private final MonLivretAService service = new MonLivretAService(comptes, livrets, dateMetier, virements);
	private final MonLivretAController controleur = new MonLivretAController(service);

	@BeforeEach
	void cliente() {
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 4, 16));
	}

	private static LivretA livret(long soldeCentimes) {
		DemandeLivretA demande = new DemandeLivretA(7L, CLIENTE, true, OUVERT_LE);
		return new LivretA("LA-0000ABCD", demande, 3L, soldeCentimes, OUVERT_LE);
	}

	// Solde, date de mise à jour, taux et date d'effet, intérêts depuis le 1er janvier, versable avant le plafond.
	@Test
	void livretDeLaCliente() {
		when(livrets.findByCustomerId(CLIENTE)).thenReturn(Optional.of(livret(124_050L)));
		MonLivretA vue = service.lire(JETON).orElseThrow();
		assertEquals("LA-0000ABCD", vue.numero());
		assertEquals(124_050L, vue.soldeCentimes());
		assertSame(OUVERT_LE, vue.soldeMisAJourLe());
		assertEquals(OUVERT_LE, vue.ouvertLe());
		assertEquals(ParametresLivretA.TAUX, vue.tauxPct());
		assertEquals(ParametresLivretA.DATE_EFFET, vue.tauxDateEffet());
		// Versé le 5 mars (Paris) : quinzaines du 16 mars et du 1er avril terminées le 16 avril.
		assertEquals(176L, vue.interetsAcquisCentimes());
		assertEquals(LocalDate.of(2026, 1, 1), vue.interetsDepuis());
		assertEquals(2_295_000L, vue.plafondCentimes());
		assertEquals(2_295_000L - 124_050L, vue.versableCentimes());
		assertFalse(vue.plafondAtteint());
		assertEquals(vue, controleur.monLivret(JETON));
	}

	@Test
	void plafondAtteint() {
		when(livrets.findByCustomerId(CLIENTE)).thenReturn(Optional.of(livret(2_295_000L)));
		MonLivretA vue = service.lire(JETON).orElseThrow();
		assertEquals(0L, vue.versableCentimes());
		assertTrue(vue.plafondAtteint());
	}

	// CU-41 : un virement rapporte à partir de la quinzaine qui suit son crédit, le versement initial depuis
	// l'ouverture.
	@Test
	void interetsAvecVirement() {
		LivretA livret = livret(124_050L);
		org.springframework.test.util.ReflectionTestUtils.setField(livret, "id", 5L);
		OffsetDateTime credite = OffsetDateTime.of(2026, 4, 3, 10, 0, 0, 0, ZoneOffset.UTC);
		VirementLivretA virement = new VirementLivretA(livret, 3L, 100_000L, credite);
		virement.effectuer(credite);
		livret.crediter(100_000L, credite);
		when(livrets.findByCustomerId(CLIENTE)).thenReturn(Optional.of(livret));
		when(virements.findByLivretAIdAndStatut(5L, VirementLivretA.EFFECTUE)).thenReturn(java.util.List.of(virement));
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 5, 1));
		MonLivretA vue = service.lire(JETON).orElseThrow();
		assertEquals(224_050L, vue.soldeCentimes());
		assertEquals(credite, vue.soldeMisAJourLe());
		// Versement initial : quinzaines des 16 mars, 1er et 16 avril (264) ; virement : quinzaine du 16 avril (71).
		assertEquals(264L + 71L, vue.interetsAcquisCentimes());
	}

	// Sans Livret A : vide, et 404 avec le message affiché à la cliente.
	@Test
	void sansLivretA() {
		when(livrets.findByCustomerId(CLIENTE)).thenReturn(Optional.empty());
		assertTrue(service.lire(JETON).isEmpty());
		DemandeRefusee refus = assertThrows(DemandeRefusee.class, () -> controleur.monLivret(JETON));
		ResponseEntity<Refus> reponse = controleur.refus(refus);
		assertEquals(HttpStatus.NOT_FOUND, reponse.getStatusCode());
		assertEquals(MonLivretAController.SANS_LIVRET_A, reponse.getBody().message());
	}

}
