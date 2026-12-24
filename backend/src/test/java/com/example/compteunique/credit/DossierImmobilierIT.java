package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.datemetier.DateMetier;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-600 contre un vrai PostgreSQL : migration V77 (ddl-auto: validate), accès, reprise, deux onglets et effacement.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.date-metier-modifiable=true", "app.fonctionnalites.outils-test=true",
		"app.fonctionnalites.simulateur-credit-immo=true", "app.fonctionnalites.demande-credit-immo=true",
		"app.credit.effacement-dossiers-ms=3600000" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class DossierImmobilierIT {

	private static final String DOSSIERS = "/dossiers-credit-immo";
	private static final String BIEN = """
			{"version": %d, "bien": {"avancement": "SIGNE", "natureBien": "ANCIEN", "usage": "RESIDENCE_PRINCIPALE",
			 "departement": "33", "commune": "7 rue Secrète, Bordeaux", "surface": 71.53, "dpe": "D", "dateLimite": "2027-02-15"}}""";
	private static final String COUT = """
			{"version": %d, "cout": {"prix": 250000, "travaux": 0, "fraisAgence": 0, "fraisNotaire": 20120}}""";
	private static final String FINANCEMENT = """
			{"version": %d, "apport": 70120, "origines": ["EPARGNE", "DONATION"], "dureeAns": 20}""";

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private DateMetier dateMetier;

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private EffacementDossiersImmobiliers effacement;

	@Autowired
	private JdbcTemplate sql;

	private Cookie cliente;

	@BeforeEach
	void contexte() {
		sql.update("delete from credit.dossier_immobilier");
		sql.update("delete from credit.simulation_immobiliere");
		dateMetier.changer(LocalDate.of(2026, 12, 24).atTime(10, 0), "Test CU-600");
		cliente = session("TEST-CLIENTE-B");
	}

	private Cookie session(String identifiant) {
		return new Cookie(ConnexionController.COOKIE_SESSION, connexion.connecter(identifiant, "Demo-Connexion1!", null).jetonSession());
	}

	private static MockHttpServletRequestBuilder corps(MockHttpServletRequestBuilder demande, String json) {
		return demande.contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private int commencer(String json) throws Exception {
		return JsonPath.read(mvc.perform(corps(post(DOSSIERS), json).cookie(cliente)).andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private int nombre(String table) {
		return sql.queryForObject("select count(*) from credit." + table, Integer.class);
	}

	@Test
	@DisplayName("Parcours complet, repris après une nouvelle connexion ; ni montant ni adresse dans les journaux")
	void parcours(CapturedOutput journaux) throws Exception {
		mvc.perform(get(DOSSIERS)).andExpect(status().isUnauthorized());
		int id = commencer("{}");
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/projet"), BIEN.formatted(1)).cookie(cliente)).andExpect(status().isOk())
				.andExpect(jsonPath("$.etape", is("COUT"))).andExpect(jsonPath("$.bien.commune", is("7 rue Secrète, Bordeaux")));
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/cout"), COUT.formatted(2)).cookie(cliente)).andExpect(status().isOk());

		cliente = session("TEST-CLIENTE-B");
		mvc.perform(get(DOSSIERS).cookie(cliente)).andExpect(jsonPath("$.dossiers", hasSize(1)))
				.andExpect(jsonPath("$.departements", hasSize(101))).andExpect(jsonPath("$.compteRequis", nullValue()));
		mvc.perform(get(DOSSIERS + "/" + id).cookie(cliente)).andExpect(jsonPath("$.etape", is("FINANCEMENT")))
				.andExpect(jsonPath("$.cout.prix", is(250000.0))).andExpect(jsonPath("$.bien.dateLimite", is("2027-02-15")));
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/financement"), FINANCEMENT.formatted(3)).cookie(cliente))
				.andExpect(status().isOk()).andExpect(jsonPath("$.montant", is(200000.0)))
				.andExpect(jsonPath("$.origines", hasSize(2))).andExpect(jsonPath("$.aCompleter", hasSize(0)))
				.andExpect(jsonPath("$.effaceLe", is("2027-06-24")));
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/financement"), FINANCEMENT.formatted(4).replace("20}", "30}")).cookie(cliente))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.champs.dureeAns", containsString("25 ans")));

		assertThat(journaux.getAll()).doesNotContain("Secrète", "250000", "20120", "70120", "71.53", "200000");
	}

	@Test
	@DisplayName("Dossier d'une autre cliente : « introuvable » pour lire, modifier et supprimer, comme un dossier inconnu")
	void autreCliente() throws Exception {
		int id = commencer("{}");
		Cookie autre = session("TEST-CLIENTE-A");
		for (int numero : new int[] { id, 999_999 }) {
			for (var demande : List.of(get(DOSSIERS + "/" + numero), corps(put(DOSSIERS + "/" + numero + "/projet"), BIEN.formatted(1)),
					corps(put(DOSSIERS + "/" + numero + "/cout"), COUT.formatted(1)),
					corps(put(DOSSIERS + "/" + numero + "/financement"), FINANCEMENT.formatted(1)), delete(DOSSIERS + "/" + numero))) {
				mvc.perform(demande.cookie(autre)).andExpect(status().isNotFound())
						.andExpect(jsonPath("$.message", is("Dossier introuvable")));
			}
		}
		mvc.perform(get(DOSSIERS).cookie(autre)).andExpect(jsonPath("$.dossiers", hasSize(0)));
		assertThat(nombre("dossier_immobilier")).isEqualTo(1);
	}

	@Test
	@DisplayName("Compte clôturé : message, aucun dossier créé ; dossier existant lisible et supprimable")
	void compteCloture() throws Exception {
		Cookie cloture = session("TEST-CLIENTE-CLOTURE");
		mvc.perform(get(DOSSIERS).cookie(cloture)).andExpect(jsonPath("$.compteRequis", containsString("compte courant ouvert")));
		mvc.perform(corps(post(DOSSIERS), "{}").cookie(cloture)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", containsString("compte courant ouvert")));
		assertThat(nombre("dossier_immobilier")).isZero();

		int id = commencer("{}");
		sql.update("update credit.dossier_immobilier set customer_id = (select customer_id from compte where statut = 'CLOTURE')");
		mvc.perform(get(DOSSIERS + "/" + id).cookie(cloture)).andExpect(status().isOk());
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/projet"), BIEN.formatted(1)).cookie(cloture)).andExpect(status().isConflict());
		mvc.perform(delete(DOSSIERS + "/" + id).cookie(cloture)).andExpect(status().isNoContent());
	}

	@Test
	@DisplayName("Deux onglets, même en même temps : une seule modification passe, l'autre reçoit un message")
	void deuxOnglets() throws Exception {
		int id = commencer("{}");
		Callable<Integer> onglet = () -> mvc.perform(corps(put(DOSSIERS + "/" + id + "/projet"), BIEN.formatted(1)).cookie(cliente))
				.andReturn().getResponse().getStatus();
		try (var ensemble = Executors.newFixedThreadPool(4)) {
			List<Integer> statuts = ensemble.invokeAll(List.of(onglet, onglet, onglet, onglet)).stream().map(f -> {
				try {
					return f.get();
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}).sorted().toList();
			assertThat(statuts).containsExactly(200, 412, 412, 412);
		}
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/projet"), BIEN.formatted(1).replace("Bordeaux", "Paris")).cookie(cliente))
				.andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.message", containsString("autre onglet")));
		mvc.perform(get(DOSSIERS + "/" + id).cookie(cliente)).andExpect(jsonPath("$.bien.commune", containsString("Bordeaux")));
	}

	@Test
	@DisplayName("Dernière simulation reprise avec sa date ; deuxième projet à confirmer, puis deux dossiers dans la liste")
	void depuisLaSimulation() throws Exception {
		mvc.perform(corps(post("/mon-simulateur-credit-immo/simulations"), """
				{"projet": {"typeBien": "ANCIEN", "usage": "RESIDENCE_PRINCIPALE", "prix": 250000, "fraisAgence": 5000,
				 "departement": "33", "proprietaireRecent": false, "apport": 43840.33}, "dureeAns": 20}""").cookie(cliente))
				.andExpect(status().isOk());
		mvc.perform(get(DOSSIERS).cookie(cliente)).andExpect(jsonPath("$.simuleeLe", containsString("2026-12-24T10:00")));
		int id = commencer("{\"depuisSimulation\": true}");
		mvc.perform(get(DOSSIERS + "/" + id).cookie(cliente)).andExpect(jsonPath("$.cout.prix", is(250000.0)))
				.andExpect(jsonPath("$.cout.fraisNotaire", nullValue())).andExpect(jsonPath("$.fraisNotaireOrigine", is("ESTIMES")))
				.andExpect(jsonPath("$.cout.proprietaireRecent", nullValue())).andExpect(jsonPath("$.dureeAns", is(20)));
		// Taux du jour, sans la réponse sur le premier achat : 5 % au lieu de 4,50 %.
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/projet"), BIEN.formatted(1)).cookie(cliente))
				.andExpect(jsonPath("$.cout.fraisNotaire", is(20119.95)));

		mvc.perform(corps(post(DOSSIERS), "{}").cookie(cliente)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", containsString("projet différent")));
		commencer("{\"autreProjet\": true}");
		mvc.perform(get(DOSSIERS).cookie(cliente)).andExpect(jsonPath("$.dossiers", hasSize(2)));
	}

	@Test
	@DisplayName("Effacement 6 mois après la dernière modification, selon la date métier : gardé la veille, effacé le jour dit")
	void effacement() throws Exception {
		int id = commencer("{}");
		dateMetier.changer(LocalDate.of(2027, 1, 10).atTime(10, 0), "Test CU-600");
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/projet"), BIEN.formatted(1)).cookie(cliente))
				.andExpect(jsonPath("$.effaceLe", is("2027-07-10")));
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/cout"), COUT.formatted(2)).cookie(cliente)).andExpect(status().isOk());
		mvc.perform(corps(put(DOSSIERS + "/" + id + "/financement"), FINANCEMENT.formatted(3)).cookie(cliente)).andExpect(status().isOk());

		dateMetier.changer(LocalDate.of(2027, 7, 9).atTime(23, 0), "Test CU-600");
		effacement.verifier();
		assertThat(nombre("dossier_immobilier")).isEqualTo(1);
		dateMetier.changer(LocalDate.of(2027, 7, 10).atTime(1, 0), "Test CU-600");
		effacement.verifier();
		assertThat(nombre("dossier_immobilier")).isZero();
		assertThat(nombre("dossier_immobilier_apport")).isZero();
	}

}
