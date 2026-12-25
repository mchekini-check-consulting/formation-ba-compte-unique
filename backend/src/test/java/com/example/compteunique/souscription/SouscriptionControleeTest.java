package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.Demande;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.souscription.GestionAvantSignature.DemandeGestion;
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
		when(souscriptions.verifierAvantCode("jeton", Produit.PER)).thenReturn(new DemandeSignature(CLIENTE, 7L, 7L));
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

	private static DemandeGestion libre(String support) {
		return new DemandeGestion(ModeGestion.LIBRE, null, new Demande(Choix.NOUVELLE, Saisie.POURCENTAGE,
				List.of(new LigneChoisie(support, new BigDecimal("100")))));
	}

	@Test
	@DisplayName("CU-528 (CU-348) : unités de compte refusées sans contrôle favorable des supports, fonds en euros accepté "
			+ "sans contrôle")
	void supportsSansAccord() {
		when(souscriptions.verifierAvantGestion("jeton", Produit.PER)).thenReturn(new DemandeSignature(CLIENTE, 7L, 7L));
		DemandeGestion uc = libre("QZ0000000215");
		for (Statut statut : new Statut[] { Statut.ATTENTE_RESPONSABLE, Statut.BLOQUE, Statut.EN_ATTENTE, Statut.REFUSE }) {
			when(conformite.controlerProposition(CLIENTE, Produit.PER, 7L)).thenReturn(new Verdict(statut, "m"));
			assertThatThrownBy(() -> controlee.choisirGestion("jeton", Produit.PER, uc)).isInstanceOf(GestionRefusee.class)
					.hasMessage("m");
		}
		verify(souscriptions, never()).choisirGestion(any(), any(), any());

		controlee.choisirGestion("jeton", Produit.PER, libre("FONDS_EUROS"));
		when(conformite.controlerProposition(CLIENTE, Produit.PER, 7L)).thenReturn(new Verdict(Statut.ACCORDE, null));
		controlee.choisirGestion("jeton", Produit.PER, uc);
		verify(souscriptions).choisirGestion("jeton", Produit.PER, uc);
		verify(souscriptions).choisirGestion("jeton", Produit.PER, libre("FONDS_EUROS"));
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
