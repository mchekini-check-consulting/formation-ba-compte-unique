package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.souscription.SouscriptionService.DemandeSignature;
import com.example.compteunique.souscription.SouscriptionService.Etat;

// CU-503 / CU-515 : le code de signature n'est envoyé qu'après un contrôle favorable.
class SouscriptionControleeTest {

	private static final UUID CLIENTE = UUID.randomUUID();

	private final SouscriptionService souscriptions = mock(SouscriptionService.class);
	private final ControleConformite conformite = mock(ControleConformite.class);
	private final SouscriptionControlee controlee = new SouscriptionControlee(souscriptions, conformite);
	private final Etat etat = mock(Etat.class);

	private void verdict(Statut statut) {
		when(souscriptions.verifierAvantCode("jeton", Produit.PER)).thenReturn(new DemandeSignature(CLIENTE, 7L));
		when(conformite.controlerSouscription(CLIENTE, Produit.PER, 7L)).thenReturn(new Verdict(statut, "m"));
	}

	@Test
	@DisplayName("Contrôle favorable ou accord du responsable : code envoyé")
	void codeEnvoye() {
		for (Statut statut : new Statut[] { Statut.VALIDE, Statut.ACCORDE }) {
			verdict(statut);
			when(souscriptions.envoyerCode("jeton", Produit.PER)).thenReturn(etat);
			assertThat(controlee.envoyerCode("jeton", Produit.PER)).isSameAs(etat);
		}
	}

	@Test
	@DisplayName("PPE, gel des avoirs, sans réponse ou refus : aucun code envoyé, l'état porte le message")
	void aucunCode() {
		for (Statut statut : new Statut[] { Statut.ATTENTE_RESPONSABLE, Statut.BLOQUE, Statut.EN_ATTENTE, Statut.REFUSE }) {
			verdict(statut);
			when(souscriptions.etat("jeton", Produit.PER)).thenReturn(etat);
			assertThat(controlee.envoyerCode("jeton", Produit.PER)).isSameAs(etat);
		}
		verify(souscriptions, never()).envoyerCode(any(), any());
	}

}
