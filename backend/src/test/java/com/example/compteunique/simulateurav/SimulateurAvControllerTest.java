package com.example.compteunique.simulateurav;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.Resultat;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie.SimulationRefusee;

// CU-548 : routes du simulateur (limite par adresse IP, refus) et outils de recette de /test/parametres.
class SimulateurAvControllerTest {

	private final SimulateurAssuranceVie simulateur = mock(SimulateurAssuranceVie.class);
	private final LimiteDeDebit limite = mock(LimiteDeDebit.class);
	private final SimulateurAvController controleur = new SimulateurAvController(simulateur, limite);

	@Test
	@DisplayName("Simulation : limite respectée → résultat ; dépassée → 429 sans calcul")
	void limiteParAdresse() {
		MockHttpServletRequest requete = new MockHttpServletRequest();
		requete.setRemoteAddr("203.0.113.7");
		Resultat resultat = new Resultat(null, null, null, null, null, List.of(), null);
		when(simulateur.simuler(null)).thenReturn(resultat);
		when(limite.autoriser(eq("203.0.113.7"), anyLong())).thenReturn(true);

		assertThat(controleur.simuler(null, requete).getBody()).isSameAs(resultat);

		when(limite.autoriser(eq("203.0.113.7"), anyLong())).thenReturn(false);
		var refus = controleur.simuler(null, requete);

		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(refus.getHeaders().getFirst("Retry-After")).isEqualTo("60");
		assertThat(((SimulateurAvController.Refus) refus.getBody()).message())
				.isEqualTo(SimulateurAvController.TROP_DE_DEMANDES);
		verify(simulateur).simuler(null);
	}

	@Test
	@DisplayName("Refus : 400 avec un message par champ ; interrupteur désactivé : 409")
	void refus() {
		var champs = controleur.refusee(new SimulationRefusee(Map.of("dureeAns", "La durée…")));
		var indisponible = controleur.refus(new DemandeRefusee(HttpStatus.CONFLICT, "bientôt"));

		assertThat(champs.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(champs.getBody().champs()).containsKey("dureeAns");
		assertThat(indisponible.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(indisponible.getBody().message()).isEqualTo("bientôt");
		verify(simulateur, never()).hypotheses();
	}

	@Test
	@DisplayName("Outils de recette : versions des deux paramètres, ajout d'une version, refus avec son code")
	void outilsDeRecette() {
		FiscaliteAssuranceVie fiscalite = mock(FiscaliteAssuranceVie.class);
		ParametresSimulateurAv parametres = mock(ParametresSimulateurAv.class);
		var test = new SimulateurAvTestController(fiscalite, parametres);
		when(fiscalite.versions()).thenReturn(List.of(SimulateurAssuranceVieTest.FISCALITE));
		when(parametres.versions()).thenReturn(List.of(SimulateurAssuranceVieTest.HYPOTHESES));
		when(fiscalite.ajouter(SimulateurAssuranceVieTest.FISCALITE)).thenReturn(SimulateurAssuranceVieTest.FISCALITE);
		when(parametres.ajouter(SimulateurAssuranceVieTest.HYPOTHESES))
				.thenReturn(SimulateurAssuranceVieTest.HYPOTHESES);

		assertThat(test.versions().fiscalite()).containsExactly(SimulateurAssuranceVieTest.FISCALITE);
		assertThat(test.versions().simulateur()).containsExactly(SimulateurAssuranceVieTest.HYPOTHESES);
		assertThat(test.ajouterFiscalite(SimulateurAssuranceVieTest.FISCALITE))
				.isEqualTo(SimulateurAssuranceVieTest.FISCALITE);
		assertThat(test.ajouterHypotheses(SimulateurAssuranceVieTest.HYPOTHESES))
				.isEqualTo(SimulateurAssuranceVieTest.HYPOTHESES);
		assertThat(test.refus(new DemandeRefusee(HttpStatus.CONFLICT, "date prise")).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
	}

}
