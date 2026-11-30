package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.recette.JournalRecette;

// Outils de recette : /test/virements sans session, cliente désignée par son identifiant.
class VirementsTestSansSessionTest {

	private final CompteService comptes = mock(CompteService.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final Compte compte = mock(Compte.class);

	@Test
	@DisplayName("Compte de la cliente saisie : IBAN masqué et virements exécutés seulement")
	void compteParIdentifiant() {
		when(comptes.compteParIdentifiant("29559120")).thenReturn(compte);
		when(compte.getIbanMasque()).thenReturn("FR76 •••• 0001");
		Mouvement execute = mouvement(true, 21L, "EXECUTE");
		List<Mouvement> mouvements = List.of(execute, mouvement(true, 22L, "REFUSE"),
				mouvement(true, null, null), mouvement(false, 23L, "EXECUTE"));
		when(comptes.mouvements(compte)).thenReturn(mouvements);
		RefusBanqueTestController routes = new RefusBanqueTestController(mock(VirementService.class), comptes, journal);

		var vue = routes.compte("29559120");

		assertThat(vue.ibanMasque()).isEqualTo("FR76 •••• 0001");
		assertThat(vue.executes()).singleElement().satisfies(v -> {
			assertThat(v.virementId()).isEqualTo(21L);
			assertThat(v.montantCentimes()).isEqualTo(1250);
		});
		assertThat(routes.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	private static Mouvement mouvement(boolean sortant, Long virement, String statut) {
		Mouvement m = mock(Mouvement.class);
		when(m.isSortant()).thenReturn(sortant);
		when(m.getVirementId()).thenReturn(virement);
		when(m.getStatutVirement()).thenReturn(statut);
		when(m.getEffectueLe()).thenReturn(OffsetDateTime.now());
		when(m.getMontantCentimes()).thenReturn(1250L);
		return m;
	}

	@Test
	@DisplayName("TECH-04 : virement entrant simulé sur le compte de la cliente saisie, journalisé")
	void entrant() {
		ReceptionVirement reception = mock(ReceptionVirement.class);
		when(comptes.compteParIdentifiant("29559120")).thenReturn(compte);
		when(compte.getIban()).thenReturn("FR7630001007941234567890185");
		when(reception.recevoir(any())).thenReturn(ReceptionVirement.Resultat.CREDITE);
		VirementTestController routes = new VirementTestController(reception, comptes, journal);

		routes.simuler(new VirementTestController.Demande("29559120", null, new BigDecimal("500000"), "Employeur", "Salaire"));

		ArgumentCaptor<VirementEntrant> recu = ArgumentCaptor.forClass(VirementEntrant.class);
		verify(reception).recevoir(recu.capture());
		assertThat(recu.getValue().iban()).isEqualTo("FR7630001007941234567890185");
		verify(journal).enregistrer("/test/virements", "Virement entrant simulé", null, "CREDITE, 500000 centimes");
		assertThat(routes.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
