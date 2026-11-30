package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.example.compteunique.activation.ActivationService;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.connexion.MotDePasseNonConformeException;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.ouverture.CreationCompte;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.recette.ClientesDeTestController.Demande;
import com.example.compteunique.virement.ReceptionVirement;
import com.example.compteunique.virement.VirementEntrant;

// Outil « Créer une cliente de test » : enchaînement des services (chaîne réelle : ClientesDeTestIT).
class ClientesDeTestTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	private static final String SECRET = "Aa1!" + UUID.randomUUID();

	private final DossierService dossierService = mock(DossierService.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final CreationCompte creation = mock(CreationCompte.class);
	private final IdentifiantConnexionService identifiants = mock(IdentifiantConnexionService.class);
	private final ActivationService activation = mock(ActivationService.class);
	private final ReceptionVirement reception = mock(ReceptionVirement.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final CompteService comptes = mock(CompteService.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final ClientesDeTestController routes = new ClientesDeTestController(outil(true));

	private ClientesDeTest outil(boolean actif) {
		return new ClientesDeTest(dossierService, dossiers, creation, identifiants, activation, reception, profils, comptes,
				journal, dateMetier, actif);
	}

	@BeforeEach
	void preparer() {
		Dossier dossier = new Dossier("ref");
		when(dossiers.findByReference(anyString())).thenReturn(Optional.of(dossier));
		when(dossiers.save(any())).thenReturn(dossier);
		Compte compte = mock(Compte.class);
		when(compte.getIdentifiantConnexionId()).thenReturn(5L);
		when(compte.getIban()).thenReturn("FR76");
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(creation.ouvrir(dossier)).thenReturn(compte);
		when(activation.interdits(5L)).thenReturn(List.of("Conforme"));
		when(identifiants.identifiantDe(5L)).thenReturn(Optional.of("12345678"));
		when(comptes.identifiantMasque(CLIENTE)).thenReturn("•••••678");
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 11, 30));
	}

	@Test
	@DisplayName("Identité « Test Conforme », compte, mot de passe, virement de 5 000 €, profil dynamique, journal masqué")
	void creer() {
		var cliente = routes.creer(new Demande("DYNAMIQUE", SECRET, SECRET));

		assertThat(cliente).isEqualTo(new ClientesDeTest.ClienteDeTest("12345678", "DYNAMIQUE", 500_000));
		ArgumentCaptor<IdentiteRequete> identite = ArgumentCaptor.forClass(IdentiteRequete.class);
		verify(dossierService).renseignerIdentite(anyString(), identite.capture());
		assertThat(identite.getValue().prenoms() + " " + identite.getValue().nomNaissance()).isEqualTo("Test Conforme");
		verify(identifiants).definirMotDePasse(5L, SECRET, SECRET, List.of("Conforme"));
		verify(reception).recevoir(new VirementEntrant("FR76", 500_000, "Outils de recette", "Virement de test", true));
		ArgumentCaptor<Reponses> reponses = ArgumentCaptor.forClass(Reponses.class);
		verify(profils).valider(eq(CLIENTE), reponses.capture(), eq(true));
		assertThat(reponses.getValue().reactionBaisse()).isEqualTo("INVESTIR");
		verify(journal).enregistrer("/test/clientes", "Cliente de test •••••678", null,
				"créée, profil DYNAMIQUE, 500000 centimes");
	}

	@Test
	@DisplayName("Refus : profil inconnu, mot de passe non conforme ; jamais de mot de passe dans un texte")
	void refus() {
		for (String profil : new String[] { null, "AUTRE" }) {
			assertThatThrownBy(() -> outil(true).creer(profil, SECRET, SECRET))
					.isInstanceOf(ClientesDeTest.ProfilInconnu.class);
		}
		verifyNoInteractions(dossierService);
		doThrow(new MotDePasseNonConformeException(List.of("Trop court", "Au moins un chiffre"))).when(identifiants)
				.definirMotDePasse(any(), any(), any(), any());
		assertThatThrownBy(() -> outil(true).creer("PRUDENT", "x", "x")).isInstanceOf(MotDePasseNonConformeException.class);
		verify(journal, never()).enregistrer(any(), any(), any(), any());

		assertThat(routes.motDePasse(new MotDePasseNonConformeException(List.of("Trop court", "Au moins un chiffre"))).getBody()
				.message()).isEqualTo("Trop court. Au moins un chiffre.");
		assertThat(routes.profil(new ClientesDeTest.ProfilInconnu()).getStatusCode().value()).isEqualTo(400);
		assertThat(new Demande("PRUDENT", SECRET, SECRET).toString()).doesNotContain(SECRET);
	}

	@Test
	@DisplayName("Preprod et prod : refusé")
	void jamaisEnProd() {
		assertThatThrownBy(() -> outil(false).creer("PRUDENT", SECRET, SECRET))
				.isInstanceOf(ClientesDeTest.OutilIndisponible.class);
		verifyNoInteractions(dossierService);
	}

}
