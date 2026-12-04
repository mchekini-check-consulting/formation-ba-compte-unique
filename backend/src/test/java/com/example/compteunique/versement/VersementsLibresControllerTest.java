package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.ModeDeGestion.ProfilNonValide;
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.Preparation;
import com.example.compteunique.versement.VersementsLibres.Vue;
import com.example.compteunique.versement.VersementsLibresController.DemandeSignature;

// AV-03 / PER-05 : routes /versements-libres et codes HTTP des refus.
class VersementsLibresControllerTest {

	private final VersementsLibres service = mock(VersementsLibres.class);
	private final VersementsLibresController routes = new VersementsLibresController(service);

	@Test
	@DisplayName("Routes : préparation, saisie, consultation, code et signature transmis au service")
	void routes() {
		UUID id = UUID.randomUUID();
		Preparation preparation = mock(Preparation.class);
		Vue vue = mock(Vue.class);
		Demande demande = new Demande(id, "AV-1", BigDecimal.TEN);
		when(service.preparer("jeton", "AV-1")).thenReturn(preparation);
		when(service.saisir("jeton", demande)).thenReturn(vue);
		when(service.consulter("jeton", id)).thenReturn(vue);
		when(service.envoyerCode("jeton", id)).thenReturn(vue);
		when(service.signer("jeton", id, "123456")).thenReturn(vue);
		when(service.signer("jeton", id, null)).thenReturn(vue);

		assertThat(routes.preparer("jeton", "AV-1")).isSameAs(preparation);
		assertThat(routes.saisir("jeton", demande)).isSameAs(vue);
		assertThat(routes.consulter("jeton", id)).isSameAs(vue);
		assertThat(routes.code("jeton", id)).isSameAs(vue);
		assertThat(routes.signature("jeton", id, new DemandeSignature("123456"))).isSameAs(vue);
		assertThat(routes.signature("jeton", id, null)).isSameAs(vue);
	}

	@Test
	@DisplayName("Refus : statut et message du service ; profil non validé 409 ; support inadapté 422 ; sans session 401")
	void refus() {
		var refus = routes.refus(new DemandeRefusee(HttpStatus.BAD_REQUEST, VersementsLibres.MESSAGE_MINIMUM));
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(refus.getBody().message()).isEqualTo("Le versement minimum est de 60 €");

		var profil = routes.profil(new ProfilNonValide());
		assertThat(profil.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(profil.getBody().message())
				.isEqualTo("Ce versement n'est pas possible tant que votre profil n'est pas validé.");

		var repartition = routes.repartition(new com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee(
				"La répartition doit totaliser 100 %", false));
		assertThat(repartition.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(repartition.getBody().message()).isEqualTo("La répartition doit totaliser 100 %");
		assertThat(routes.inadapte(new SupportInadapte()).getStatusCode())
				.isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(routes.inadapte(new AllocationImpossible("impossible")).getBody().message()).isEqualTo("impossible");
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

}
