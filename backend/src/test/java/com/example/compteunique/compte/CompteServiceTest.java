package com.example.compteunique.compte;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.connexion.ConnexionService;

class CompteServiceTest {

	private static final String JETON = "jeton";
	private static final Long CLIENTE = 7L;
	private static final UUID TITULAIRE = UUID.randomUUID();

	private final ConnexionService connexion = mock(ConnexionService.class);
	private final CompteRepository comptes = mock(CompteRepository.class);
	private final JournalSecuriteRepository journal = mock(JournalSecuriteRepository.class);
	private final MouvementRepository mouvements = mock(MouvementRepository.class);
	private final CompteService service = new CompteService(connexion, comptes, journal, mouvements);
	private final Compte compte = new Compte(1L, TITULAIRE, Iban.de("99000000001"), CLIENTE, OffsetDateTime.now());

	@BeforeEach
	void clienteConnectee() {
		when(connexion.idDeLaSession(JETON)).thenReturn(Optional.of(CLIENTE));
	}

	private void clienteAvecCompte() {
		when(comptes.findByIdentifiantConnexionId(CLIENTE)).thenReturn(Optional.of(compte));
	}

	private EvenementSecurite evenementEnregistre() {
		ArgumentCaptor<EvenementSecurite> evenement = ArgumentCaptor.forClass(EvenementSecurite.class);
		verify(journal).save(evenement.capture());
		return evenement.getValue();
	}

	@Test
	void laListeNeContientQueLesComptesDuCustomerIdDeLaCliente() {
		clienteAvecCompte();
		when(comptes.findByCustomerId(TITULAIRE)).thenReturn(List.of(compte));

		assertEquals(List.of(compte), service.mesComptes(JETON));
	}

	@Test
	void uneClienteSansCompteAUneListeVide() {
		when(comptes.findByIdentifiantConnexionId(CLIENTE)).thenReturn(Optional.empty());

		assertThat(service.mesComptes(JETON)).isEmpty();
		verify(comptes, never()).findByCustomerId(any());
	}

	@Test
	void sansSessionLaListeEstRefusee() {
		when(connexion.idDeLaSession(null)).thenReturn(Optional.empty());

		assertThrows(ClienteNonConnecteeException.class, () -> service.mesComptes(null));
	}

	@Test
	void laTitulaireConsulteSonCompteSansEvenementAuJournal() {
		clienteAvecCompte();
		when(comptes.findByIdAndCustomerId(5L, TITULAIRE)).thenReturn(Optional.of(compte));

		assertSame(compte, service.consulter(JETON, "5"));
		verify(journal, never()).save(any());
	}

	@Test
	void leCompteDUneAutreClienteEstRefuseEtEnregistreAuJournal() {
		clienteAvecCompte();
		when(comptes.findByIdAndCustomerId(6L, TITULAIRE)).thenReturn(Optional.empty());

		assertThrows(CompteInaccessibleException.class, () -> service.consulter(JETON, "6"));

		EvenementSecurite evenement = evenementEnregistre();
		assertEquals(EvenementSecurite.ACCES_COMPTE_REFUSE, evenement.getEvenement());
		assertEquals(CLIENTE, evenement.getIdentifiantConnexionId());
		assertEquals(TITULAIRE, evenement.getCustomerId());
		assertEquals("6", evenement.getCompteDemande());
		assertThat(evenement.getSurvenuLe()).isNotNull();
	}

	@Test
	void unIdentifiantQuiNEstPasUnNombreEstRefuseCommeUnCompteInexistant() {
		clienteAvecCompte();

		assertThrows(CompteInaccessibleException.class, () -> service.consulter(JETON, "abc"));

		assertEquals("abc", evenementEnregistre().getCompteDemande());
	}

	@Test
	void unIdentifiantTropLongEstTronqueDansLeJournal() {
		clienteAvecCompte();

		assertThrows(CompteInaccessibleException.class, () -> service.consulter(JETON, "9".repeat(100)));

		assertEquals("9".repeat(EvenementSecurite.COMPTE_DEMANDE_MAX), evenementEnregistre().getCompteDemande());
	}

	@Test
	void uneClienteSansCompteEstRefuseeEtEnregistreeSansCustomerId() {
		when(comptes.findByIdentifiantConnexionId(CLIENTE)).thenReturn(Optional.empty());

		assertThrows(CompteInaccessibleException.class, () -> service.consulter(JETON, "5"));

		assertNull(evenementEnregistre().getCustomerId());
	}

	@Test
	void lesMouvementsSontLusPourLeCompteDonne() {
		ReflectionTestUtils.setField(compte, "id", 5L);
		Mouvement mouvement = new Mouvement(5L, 1250, "Loyer", "Emetteur Test", true, OffsetDateTime.now());
		when(mouvements.findTop50ByCompteIdOrderByEffectueLeDescIdDesc(5L)).thenReturn(List.of(mouvement));

		assertEquals(List.of(mouvement), service.mouvements(compte));
	}

	@Test
	void sansSessionLaConsultationEstRefuseeSansEvenementAuJournal() {
		when(connexion.idDeLaSession(null)).thenReturn(Optional.empty());

		assertThrows(ClienteNonConnecteeException.class, () -> service.consulter(null, "5"));
		verify(journal, never()).save(any());
	}

	@Test
	void outilsDeRecetteLaClienteEstDesigneeParSonIdentifiant() {
		clienteAvecCompte();
		when(connexion.idParIdentifiant("29559120")).thenReturn(Optional.of(CLIENTE));
		when(connexion.identifiantMasque(CLIENTE)).thenReturn("•••••120");
		when(comptes.findByCustomerId(TITULAIRE)).thenReturn(List.of(compte));

		assertEquals(compte, service.compteParIdentifiant("29559120"));
		assertEquals(compte, service.compteDe(TITULAIRE));
		assertEquals("•••••120", service.identifiantMasque(TITULAIRE));
		assertEquals("inconnue", service.identifiantMasque(UUID.randomUUID()));
		when(connexion.idParIdentifiant("x")).thenReturn(Optional.empty());
		org.junit.jupiter.api.Assertions.assertThrows(CompteInaccessibleException.class,
				() -> service.compteParIdentifiant("x"));
		UUID inconnue = UUID.randomUUID();
		org.junit.jupiter.api.Assertions.assertThrows(CompteInaccessibleException.class,
				() -> service.compteDe(inconnue));
	}

}
