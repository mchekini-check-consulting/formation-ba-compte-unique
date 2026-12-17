package com.example.compteunique.simulateurper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.fiscalite.FiscalitePer;
import com.example.compteunique.simulateurav.LimiteDeDebit;
import com.example.compteunique.simulateurper.SimulateurPer.Resultat;
import com.example.compteunique.simulateurper.SimulateurPer.SimulationRefusee;

// CU-555 : routes du simulateur PER (limite par adresse IP, refus) et outils de recette de /test/parametres.
class SimulateurPerControllerTest {

	private final SimulateurPer simulateur = mock(SimulateurPer.class);
	private final LimiteDeDebit limite = mock(LimiteDeDebit.class);
	private final SimulateurPerController controleur = new SimulateurPerController(simulateur, limite);

	@Test
	@DisplayName("Simulation : limite respectée → résultat ; dépassée → 429 sans calcul ; refus 400 et 409")
	void routes() {
		MockHttpServletRequest requete = new MockHttpServletRequest();
		requete.setRemoteAddr("203.0.113.7");
		Resultat resultat = new Resultat(null, null, null, null, null, null, null, null, null, List.of(), List.of(),
				List.of(), null);
		when(simulateur.simuler(null)).thenReturn(resultat);
		when(limite.autoriser(eq("203.0.113.7"), anyLong())).thenReturn(true);
		assertThat(controleur.simuler(null, requete).getBody()).isSameAs(resultat);

		when(limite.autoriser(eq("203.0.113.7"), anyLong())).thenReturn(false);
		var refus = controleur.simuler(null, requete);
		assertThat(refus.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(refus.getHeaders().getFirst("Retry-After")).isEqualTo("60");
		verify(simulateur).simuler(null);

		assertThat(controleur.hypotheses()).isNull();
		var champs = controleur.refusee(new SimulationRefusee(Map.of("ageDepart", "…")));
		assertThat(champs.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(champs.getBody().champs()).containsKey("ageDepart");
		var indisponible = controleur.refus(new DemandeRefusee(HttpStatus.CONFLICT, "bientôt"));
		assertThat(indisponible.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}

	@Test
	@DisplayName("Outils de recette : versions des deux paramètres, ajout d'une version, refus avec son code")
	void outilsDeRecette() {
		FiscalitePer fiscalite = mock(FiscalitePer.class);
		ParametresSimulateurPer parametres = mock(ParametresSimulateurPer.class);
		var test = new SimulateurPerTestController(fiscalite, parametres);
		when(fiscalite.versions()).thenReturn(List.of(SimulateurPerTest.FISCALITE));
		when(parametres.versions()).thenReturn(List.of(SimulateurPerTest.HYPOTHESES));
		when(fiscalite.ajouter(SimulateurPerTest.FISCALITE)).thenReturn(SimulateurPerTest.FISCALITE);
		when(parametres.ajouter(SimulateurPerTest.HYPOTHESES)).thenReturn(SimulateurPerTest.HYPOTHESES);

		assertThat(test.versions().fiscalite()).containsExactly(SimulateurPerTest.FISCALITE);
		assertThat(test.versions().simulateur()).containsExactly(SimulateurPerTest.HYPOTHESES);
		assertThat(test.ajouterFiscalite(SimulateurPerTest.FISCALITE)).isEqualTo(SimulateurPerTest.FISCALITE);
		assertThat(test.ajouterHypotheses(SimulateurPerTest.HYPOTHESES)).isEqualTo(SimulateurPerTest.HYPOTHESES);
		assertThat(test.refus(new DemandeRefusee(HttpStatus.CONFLICT, "date prise")).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
	}

}
