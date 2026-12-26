package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;

/** CU-543 (PO 09/12/2026) : motif lisible de la ligne « virement refusé », jamais de donnée ni d'IBAN. */
class MotifsVirementTest {

	private static String motif(String message) {
		return VirementService.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST, message));
	}

	@Test
	@DisplayName("Chaque refus de virement a son code lisible")
	void codesLisibles() {
		assertThat(motif(VirementService.CODE_INCORRECT)).isEqualTo("CODE_SMS_FAUX");
		assertThat(motif(VirementService.VIREMENT_ANNULE)).isEqualTo("TROIS_CODES_FAUX");
		assertThat(motif(VirementService.CODE_EXPIRE)).isEqualTo("CODE_EXPIRE");
		assertThat(motif(VirementService.SOLDE_INSUFFISANT)).isEqualTo("SOLDE_INSUFFISANT");
		assertThat(VirementService.motif(new SeuilAtteint(HttpStatus.CONFLICT, SeuilAtteint.Seuil.SEMAINE, 2, 1, true)))
				.isEqualTo("SEUIL_SEMAINE");
		assertThat(motif(VirementService.COMPTE_CLOTURE)).isEqualTo("COMPTE_CLOTURE");
	}

	@Test
	@DisplayName("Refus sans code connu : AUTRE ; erreur technique : pas de motif (seul err est écrit)")
	void autreEtTechnique() {
		assertThat(motif("Message inconnu")).isEqualTo("AUTRE");
		assertThat(VirementService.motif(new IllegalStateException("panne"))).isNull();
	}

}
