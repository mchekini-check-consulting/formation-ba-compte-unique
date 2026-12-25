package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;

/** CU-543 (PO 09/12/2026) : motif lisible de la ligne « souscription refusée », jamais de donnée de la cliente. */
class MotifsSouscriptionTest {

	private static String motif(String message) {
		return SouscriptionService.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST, message));
	}

	@Test
	@DisplayName("Chaque refus de souscription a son code lisible")
	void codesLisibles() {
		assertThat(motif(SouscriptionService.CODE_INCORRECT)).isEqualTo("CODE_SMS_FAUX");
		assertThat(motif(SouscriptionService.CODE_EXPIRE)).isEqualTo("CODE_EXPIRE");
		assertThat(motif(SouscriptionService.MESSAGE_MINIMUM.get(Produit.PER))).isEqualTo("MONTANT_SOUS_MINIMUM");
		assertThat(motif(SouscriptionService.ABANDONNEE)).isEqualTo("SOUSCRIPTION_ABANDONNEE");
		assertThat(motif(SouscriptionService.ABANDON_IMPOSSIBLE)).isEqualTo("CONTROLE_NON_ABOUTI");
		assertThat(motif(SouscriptionService.PROFIL_REQUIS)).isEqualTo("PROFIL_NON_VALIDE");
		assertThat(motif(SouscriptionService.SOLDE_INSUFFISANT)).isEqualTo("SOLDE_INSUFFISANT");
		assertThat(motif(String.format(SouscriptionService.BLOQUEE, "12 h 30"))).isEqualTo("SIGNATURE_BLOQUEE");
	}

	@Test
	@DisplayName("Refus sans code connu : AUTRE ; erreur technique : pas de motif (seul err est écrit)")
	void autreEtTechnique() {
		assertThat(motif("Message inconnu")).isEqualTo("AUTRE");
		assertThat(SouscriptionService.motif(new IllegalStateException("panne"))).isNull();
	}

}
