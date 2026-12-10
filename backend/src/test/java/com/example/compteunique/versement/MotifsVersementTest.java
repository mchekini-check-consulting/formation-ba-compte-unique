package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.gestion.ModeDeGestion.ProfilNonValide;

/** CU-543 (PO 09/12/2026) : motif lisible de la ligne « versement refusé », jamais de donnée de la cliente. */
class MotifsVersementTest {

	private static String motif(String message) {
		return VersementsLibres.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST, message));
	}

	@Test
	@DisplayName("Chaque refus du versement libre a son code lisible")
	void codesLisibles() {
		assertThat(motif(VersementsLibres.CODE_INCORRECT)).isEqualTo("CODE_SMS_FAUX");
		assertThat(motif(VersementsLibres.ABANDON)).isEqualTo("CODE_EXPIRE");
		assertThat(motif(VersementsLibres.MESSAGE_MINIMUM)).isEqualTo("MONTANT_SOUS_MINIMUM");
		assertThat(motif(VersementsLibres.SOLDE_INSUFFISANT)).isEqualTo("SOLDE_INSUFFISANT");
		assertThat(motif(VersementsLibres.CODE_REQUIS)).isEqualTo("CODE_NON_DEMANDE");
		assertThat(motif(String.format(VersementsLibres.BLOQUE, "12 h 30"))).isEqualTo("SIGNATURE_BLOQUEE");
		assertThat(VersementsLibres.motif(new ProfilNonValide())).isEqualTo("PROFIL_NON_VALIDE");
	}

	@Test
	@DisplayName("Refus sans code connu : AUTRE ; erreur technique : pas de motif (seul err est écrit)")
	void autreEtTechnique() {
		assertThat(motif("Message inconnu")).isEqualTo("AUTRE");
		assertThat(VersementsLibres.motif(new IllegalStateException("panne"))).isNull();
	}


	@Test
	@DisplayName("Refus en 5xx (service indisponible) : échec technique ; autres refus : refus métier")
	void natureDuRefus() {
		assertThat(new DemandeRefusee(HttpStatus.SERVICE_UNAVAILABLE, "indisponible").technique()).isTrue();
		assertThat(new DemandeRefusee(HttpStatus.BAD_REQUEST, VersementsLibres.CODE_INCORRECT).technique()).isFalse();
	}

}
