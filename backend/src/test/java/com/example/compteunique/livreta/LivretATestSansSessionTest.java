package com.example.compteunique.livreta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.recette.JournalRecette;

// Outils de recette : /test/livret-a sans session (cliente désignée par son identifiant), accord PPE du Livret A (CU-28).
class LivretATestSansSessionTest {

	private static final UUID CLIENTE = UUID.randomUUID();

	private final LivretAService service = mock(LivretAService.class);
	private final IdentiteLivretAService identites = mock(IdentiteLivretAService.class);
	private final CompteService comptes = mock(CompteService.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final LivretATestController routes = new LivretATestController(service, identites,
			mock(ClotureLivretAService.class), comptes, journal);

	private ControleIdentiteLivretA ppe() {
		ControleIdentiteLivretA controle = new ControleIdentiteLivretA(3L, CLIENTE, false, OffsetDateTime.now());
		controle.recevoirResultat(ResultatSanctions.CORRESPONDANCE_PEP, 1, OffsetDateTime.now());
		return controle;
	}

	@Test
	@DisplayName("Démarche de la cliente dont l'identifiant est saisi, sans aucune donnée d'identité")
	void demarche() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteParIdentifiant("29559120")).thenReturn(compte);
		ControleIdentiteLivretA controle = ppe();
		when(identites.dernierControle(CLIENTE))
				.thenReturn(Optional.of(new IdentiteLivretAService.Suivi(controle, null)));
		when(service.etat(CLIENTE)).thenReturn(Optional.empty());

		var vue = routes.demarche("29559120");

		assertThat(vue.demande()).isNull();
		assertThat(vue.controle().reference()).isEqualTo(controle.getReference());
		assertThat(vue.controle().statut()).isEqualTo(StatutControleIdentite.ATTENTE_RESPONSABLE);
		DemandeLivretA demande = new DemandeLivretA(3L, CLIENTE, true, OffsetDateTime.now());
		when(service.etat(CLIENTE)).thenReturn(Optional.of(new LivretAService.Suivi(demande, null)));
		assertThat(routes.demarche("29559120").demande().reference()).isEqualTo(demande.getReference());
		assertThat(routes.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("Démarches PPE en attente (identifiant masqué), accord journalisé")
	void accordResponsable() {
		ControleIdentiteLivretA controle = ppe();
		when(identites.enAttenteResponsable()).thenReturn(List.of(controle));
		when(comptes.identifiantMasque(CLIENTE)).thenReturn("•••••120");
		assertThat(routes.enAttente()).singleElement().satisfies(e -> assertThat(e.cliente()).isEqualTo("•••••120"));

		controle.validerParResponsable(OffsetDateTime.now());
		when(identites.validerParResponsable(controle.getReference())).thenReturn(controle);
		assertThat(routes.validerParResponsable(controle.getReference()).statut())
				.isEqualTo(StatutControleIdentite.VALIDE);
		verify(journal).enregistrer("/test/livret-a", "Livret A, cliente •••••120",
				StatutControleIdentite.ATTENTE_RESPONSABLE, StatutControleIdentite.VALIDE);
	}

}
