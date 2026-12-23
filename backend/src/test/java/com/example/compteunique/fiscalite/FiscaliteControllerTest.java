package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.BaremesImpot.Tranche;
import com.example.compteunique.fiscalite.Fiscalite.AnneeVersements;
import com.example.compteunique.fiscalite.Fiscalite.Import;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.SaisieRefusee;
import com.example.compteunique.fiscalite.Fiscalite.Vue;

// PER-08 (CU-315) : routes /situation-fiscale et codes HTTP des refus.
class FiscaliteControllerTest {

	private final Fiscalite service = mock(Fiscalite.class);
	private final BaremesImpot baremes = mock(BaremesImpot.class);
	private final FiscaliteController routes = new FiscaliteController(service, baremes);

	@Test
	@DisplayName("Routes : situation et saisie transmises au service")
	void routes() {
		Vue vue = mock(Vue.class);
		Saisie saisie = new Saisie("5000", 2026, 30);
		when(service.situation("jeton")).thenReturn(vue);
		when(service.saisir("jeton", saisie)).thenReturn(vue);

		assertThat(routes.situation("jeton")).isSameAs(vue);
		assertThat(routes.saisir("jeton", saisie)).isSameAs(vue);

		AnneeVersements annee = mock(AnneeVersements.class);
		when(service.versements("jeton", 2026)).thenReturn(annee);
		assertThat(routes.versements("jeton", 2026)).isSameAs(annee);
	}

	@Test
	@DisplayName("CU-545 : import de l'avis (corps contrôlé) et barème d'une année, après contrôle de l'accès")
	void routesImport() {
		Vue vue = mock(Vue.class);
		when(service.importer("jeton", new Import("4710", 2026, 30, "TEXTE"))).thenReturn(vue);
		List<Tranche> tranches = List.of(new Tranche(0, 0), new Tranche(11601, 11));
		when(baremes.tranches(2025)).thenReturn(tranches);

		assertThat(routes.importer("jeton", Map.of("plafondEuros", "4710", "anneePlafond", 2026, "tmi", 30,
				"methode", "TEXTE"))).isSameAs(vue);
		assertThat(routes.bareme("jeton", 2025)).isSameAs(tranches);
		verify(service).verifierAcces("jeton");
	}

	@Test
	@DisplayName("Refus : saisie 400 avec le message par champ ; interrupteur 409 ; sans session 401 ; sans compte 404")
	void refus() {
		var saisie = routes.saisieRefusee(new SaisieRefusee(Map.of("plafondEuros", Fiscalite.MESSAGE_PLAFOND)));
		assertThat(saisie.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(saisie.getBody().message()).isEqualTo("Saisissez le montant indiqué sur votre avis d'imposition");
		assertThat(saisie.getBody().champs()).containsEntry("plafondEuros", Fiscalite.MESSAGE_PLAFOND);

		var indisponible = routes.refus(new DemandeRefusee(HttpStatus.CONFLICT, Fiscalite.INDISPONIBLE));
		assertThat(indisponible.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(indisponible.getBody().message()).isEqualTo(Fiscalite.INDISPONIBLE);
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
