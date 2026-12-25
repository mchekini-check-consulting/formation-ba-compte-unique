package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

import jakarta.servlet.http.Cookie;

// CU-584 / CU-589 contre un vrai PostgreSQL : migrations V73 à V76 (ddl-auto: validate), barèmes datés, visiteuse et
// cliente connectée.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.taux-usure-modifiable=true", "app.test.date-metier-modifiable=true",
		"app.fonctionnalites.outils-test=true", "app.fonctionnalites.simulateur-credit=true",
		"app.fonctionnalites.simulateur-credit-immo=true", "app.simulateur-av.limite-par-minute=20" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class SimulateurImmobilierIT {

	private static final String VISITEUSE = "/simulateur-credit-immo";
	private static final String CLIENTE = "/mon-simulateur-credit-immo";
	private static final String PRET = """
			{"projet": {"typeBien": "ANCIEN", "usage": "RESIDENCE_PRINCIPALE", "prix": 187654.32, "travaux": 0,
			 "fraisNotaire": 12345.68, "apport": 0}, "dureeAns": 20,
			 "charges": {"revenus": 4567.89, "creditsGardes": 200, "logement": 801.23, "nature": "LOYER"}}""";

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
	private JdbcTemplate sql;

	@Autowired
	private SimulationImmobiliereRepository simulations;

	@BeforeEach
	void baremesDuTrimestre() {
		sql.update("delete from credit.bareme where de_test or date_debut > date '2026-10-01'");
		sql.update("delete from credit.simulation_immobiliere");
		sql.update("delete from alertes.journal where origine = 'Barèmes de crédit'");
		aujourdhui(LocalDate.of(2026, 12, 23));
	}

	private void aujourdhui(LocalDate jour) {
		dateMetier.changer(jour.atTime(10, 0), "Test CU-589");
	}

	private int nombre(String table) {
		return sql.queryForObject("select count(*) from " + table, Integer.class);
	}

	private static MockHttpServletRequestBuilder simuler(String adresse, String ip) {
		return post(adresse + "/simulations").contentType(MediaType.APPLICATION_JSON).content(PRET)
				.with(r -> { r.setRemoteAddr(ip); return r; });
	}

	/** 50 000 € sur 10 ans : TAEG de 4,91 %, au-dessus du taux d'usure. */
	private static MockHttpServletRequestBuilder nonPropose(String adresse, String ip) {
		return simuler(adresse, ip).content(PRET.replace("187654.32", "37654.32").replace("\"dureeAns\": 20", "\"dureeAns\": 10"));
	}

	private void officielles2027() {
		sql.update("""
				insert into credit.bareme (type, valeur, date_debut, date_fin, source, ajoute_le)
				select type, valeur + 0.15, date '2027-01-01', date '2027-03-31', 'Test, pas une valeur officielle', now()
				from credit.bareme where type like 'USURE%' and not de_test""");
	}

	@Test
	@DisplayName("Visiteuse : résultat sans session, rien en base, aucun montant dans les journaux ; 429 au-delà de la limite")
	void visiteuse(CapturedOutput journaux) throws Exception {
		mvc.perform(get(VISITEUSE)).andExpect(status().isOk()).andExpect(jsonPath("$.taux", hasSize(3)))
				.andExpect(jsonPath("$.declaration", nullValue()));
		mvc.perform(simuler(VISITEUSE, "10.5.8.1")).andExpect(status().isOk())
				.andExpect(jsonPath("$.mensualite", is(1240.99))).andExpect(jsonPath("$.taegPct", is(4.58)))
				.andExpect(jsonPath("$.tauxUsurePct", is(5.4))).andExpect(jsonPath("$.tauxEffortPct", is(31.55)));
		mvc.perform(post(VISITEUSE + "/simulations").contentType(MediaType.APPLICATION_JSON)
				.content(PRET.replace("\"dureeAns\": 20", "\"dureeAns\": 20.5")).with(r -> { r.setRemoteAddr("10.5.8.1"); return r; }))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.champs.dureeAns", containsString("années entières")));

		mvc.perform(nonPropose(VISITEUSE, "10.5.8.9")).andExpect(status().isUnprocessableContent());

		assertThat(nombre("credit.simulation_immobiliere")).isZero();
		assertThat(Journaux.sansHeure(journaux)).doesNotContain("187654", "12345.68", "4567.89", "801.23", "1240.99", "37654");
		for (int i = 0; i < 18; i++) {
			mvc.perform(simuler(VISITEUSE, "10.5.8.1")).andExpect(status().isOk());
		}
		mvc.perform(simuler(VISITEUSE, "10.5.8.1")).andExpect(status().isTooManyRequests());
	}

	@Test
	@DisplayName("Cliente : déclaration préremplie et jamais modifiée, simulation gardée telle quelle quand un barème change")
	void cliente(CapturedOutput journaux) throws Exception {
		mvc.perform(get(CLIENTE)).andExpect(status().isUnauthorized());
		mvc.perform(simuler(CLIENTE, "10.5.8.2")).andExpect(status().isUnauthorized());

		Cookie session = new Cookie(ConnexionController.COOKIE_SESSION,
				connexion.connecter("TEST-CLIENTE-B", "Demo-Connexion1!", null).jetonSession());
		mvc.perform(put("/situation-financiere").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"revenusNets\": 4500, \"loyerOuCreditImmobilier\": 800, \"creditsEnCours\": 200}"))
				.andExpect(status().isOk());
		mvc.perform(get(CLIENTE).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.declaration.revenus", is(4500.0)))
				.andExpect(jsonPath("$.declaration.logement", is(800.0)));
		mvc.perform(simuler(CLIENTE, "10.5.8.2").cookie(session)).andExpect(status().isOk());

		mvc.perform(nonPropose(CLIENTE, "10.5.8.2").cookie(session)).andExpect(status().isUnprocessableContent());
		assertThat(nombre("credit.simulation_immobiliere")).isEqualTo(1);
		var avant = sql.queryForMap("select * from credit.simulation_immobiliere");

		officielles2027();
		aujourdhui(LocalDate.of(2027, 1, 1));
		mvc.perform(simuler(CLIENTE, "10.5.8.2").cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.tauxUsurePct", is(5.55)));

		assertThat(sql.queryForList("select taux_usure_pct from credit.simulation_immobiliere order by id",
				BigDecimal.class)).containsExactly(new BigDecimal("5.40"), new BigDecimal("5.55"));
		assertThat(sql.queryForMap("select * from credit.simulation_immobiliere order by id limit 1")).isEqualTo(avant)
				.containsEntry("taux_nominal_pct", new BigDecimal("3.80")).containsEntry("taux_assurance_pct", new BigDecimal("0.30"))
				.containsEntry("frais_dossier", new BigDecimal("1000.00"))
				.containsEntry("montant", new BigDecimal("200000.00")).containsEntry("frais_garantie", new BigDecimal("2660.00"))
				.containsEntry("taux_effort_pct", new BigDecimal("31.55")).doesNotContainKeys("revenus", "loyer");
		assertThat(sql.queryForObject("select count(*) from credit.situation_financiere where revenus_nets = 4500 and "
				+ "loyer_ou_credit_immobilier = 800 and credits_en_cours = 200", Integer.class)).isEqualTo(1);
		assertThat(nombre("credit.situation_financiere")).isEqualTo(1);
		assertThat(Journaux.sansHeure(journaux)).doesNotContain("187654", "12345.68", "4567.89", "801.23", "1240.99", "37654");
	}

	@Test
	@DisplayName("01/01/2027 sans nouvelle valeur : aucun résultat et une seule alerte, même après 10 essais simultanés")
	void baremePerime() throws Exception {
		aujourdhui(LocalDate.of(2027, 1, 1));
		mvc.perform(get(VISITEUSE)).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.message", is("Le simulateur est momentanément indisponible.")));
		List<Callable<Integer>> essais = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			essais.add(() -> mvc.perform(simuler(VISITEUSE, "10.5.8.3")).andReturn().getResponse().getStatus());
		}
		try (var ensemble = Executors.newFixedThreadPool(5)) {
			for (var essai : ensemble.invokeAll(essais)) {
				assertThat(essai.get()).isEqualTo(503);
			}
		}
		assertThat(sql.queryForList("select message from alertes.journal where origine = 'Barèmes de crédit'", String.class))
				.singleElement().asString().contains("USURE_IMMO_20_ANS_ET_PLUS (fin le 31/12/2026)")
				.doesNotContain("187654");
	}

	@Test
	@DisplayName("Valeur de test, puis valeur officielle du 01/01/2027 : l'officielle s'applique ; retour noté au journal")
	void valeurDeTest() throws Exception {
		mvc.perform(post("/test/baremes-credit").contentType(MediaType.APPLICATION_JSON).content(
				"{\"type\": \"USURE_IMMO_20_ANS_ET_PLUS\", \"valeur\": 6.1, \"dateDebut\": \"2026-12-01\"}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("date de fin")));
		mvc.perform(post("/test/baremes-credit").contentType(MediaType.APPLICATION_JSON).content("""
				{"type": "USURE_IMMO_20_ANS_ET_PLUS", "valeur": 6.1, "dateDebut": "2026-12-01", "dateFin": "2027-03-31"}"""))
				.andExpect(status().isOk()).andExpect(jsonPath("$.deTest", is(true)));
		mvc.perform(simuler(VISITEUSE, "10.5.8.4")).andExpect(jsonPath("$.tauxUsurePct", is(6.1)));

		officielles2027();
		mvc.perform(simuler(VISITEUSE, "10.5.8.4")).andExpect(jsonPath("$.tauxUsurePct", is(6.1)));
		aujourdhui(LocalDate.of(2027, 1, 1));
		mvc.perform(simuler(VISITEUSE, "10.5.8.4")).andExpect(jsonPath("$.tauxUsurePct", is(5.55)));

		mvc.perform(post("/test/baremes-credit/valeurs-officielles")).andExpect(status().isOk());
		mvc.perform(get("/test/baremes-credit")).andExpect(jsonPath("$[?(@.deTest == true && @.retiree == false)]", hasSize(0)))
				.andExpect(jsonPath("$[?(@.deTest == true)]", hasSize(1)));
		mvc.perform(get("/test/journal")).andExpect(jsonPath("$[0].objet", is("Barèmes de crédit")))
				.andExpect(jsonPath("$[1].apres", containsString("6,10 % (valeur de test")));
	}

	private static MockHttpServletRequestBuilder estimer(String departement, String usage, String proprietaire, String ip) {
		return post(VISITEUSE + "/frais-notaire").contentType(MediaType.APPLICATION_JSON).content("""
				{"typeBien": "%s", "usage": %s, "prix": 250000, "departement": %s, "proprietaireRecent": %s}"""
				.formatted(departement == null ? "NEUF" : "ANCIEN", usage, departement == null ? null : "\"" + departement + "\"",
						proprietaire))
				.with(r -> { r.setRemoteAddr(ip); return r; });
	}

	@ParameterizedTest
	@CsvSource({ "33, , 20119.95", "33, false, 18840.33", "06, , 18840.33", "06, false, 18840.33", "36, , 17048.85",
			"36, false, 17048.85", ", , 6111.20", "971, , 19162.54", "972, , 20468.15", "973, , 20119.95", "974, , 20779.94",
			"976, , 19223.49", "05, , 18840.33", "2A, , 20119.95" })
	@DisplayName("CU-590 : frais de notaire de 250 000 €, calculés avec les taux et tarifs enregistrés")
	void fraisDeNotaire(String departement, String proprietaire, double total) throws Exception {
		mvc.perform(estimer(departement, "\"RESIDENCE_PRINCIPALE\"", proprietaire, "10.5.8." + (100 + (int) (total % 97))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.total", is(total)));
	}

	@Test
	@DisplayName("CU-590 : taux des 101 départements au 01/06/2026, avec leur source ; 5 % jusqu'au 31/03/2028 au plus")
	void tauxDesDepartements() {
		assertThat(sql.queryForList("select departement from credit.taux_departement", String.class))
				.containsExactlyInAnyOrderElementsOf(Departements.TOUS.stream().map(Departements.Departement::code).toList());
		assertThat(sql.queryForList("select departement from credit.taux_departement where taux_pct = 4.50", String.class))
				.containsExactlyInAnyOrder("05", "06", "07", "16", "26", "48", "60", "65", "71", "971", "976");
		assertThat(sql.queryForList("select departement from credit.taux_departement where taux_pct = 3.80", String.class))
				.containsExactly("36");
		assertThat(sql.queryForObject("select count(*) from credit.taux_departement where taux_pct = 5 and date_fin = "
				+ "date '2028-03-31' and source like 'impots.gouv.fr%'", Integer.class)).isEqualTo(89);
	}

	@Test
	@DisplayName("CU-590 : Hautes-Alpes au 01/01/2027, aucune estimation, une seule alerte ; la saisie du montant reste possible")
	void hautesAlpes(CapturedOutput journaux) throws Exception {
		aujourdhui(LocalDate.of(2026, 12, 31));
		mvc.perform(estimer("05", null, null, "10.5.8.5")).andExpect(jsonPath("$.total", is(18840.33)));
		officielles2027();
		aujourdhui(LocalDate.of(2027, 1, 1));
		for (int i = 0; i < 5; i++) {
			mvc.perform(estimer("05", null, null, "10.5.8.5")).andExpect(status().isUnprocessableContent())
					.andExpect(jsonPath("$.message", containsString("Saisissez le montant donné par votre notaire")));
		}
		String avecDepartement = PRET.replace("\"apport\"", "\"departement\": \"05\", \"apport\"");
		mvc.perform(simuler(VISITEUSE, "10.5.8.5").content(avecDepartement.replace("\"fraisNotaire\": 12345.68, ", "")))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.champs.fraisNotaire", containsString("pour ce département")));
		mvc.perform(simuler(VISITEUSE, "10.5.8.5").content(avecDepartement)).andExpect(status().isOk());

		assertThat(sql.queryForList("select message from alertes.journal where origine = 'Barèmes de crédit'", String.class))
				.containsExactly("Frais de notaire non estimés, taux du département 05 absent ou périmé (fin le 31/12/2026)");
		assertThat(Journaux.sansHeure(journaux)).doesNotContain("250000", "187654");
	}

	@Test
	@DisplayName("CU-590 : l'estimation compte dans la limite de débit ; jamais de montant dans les journaux")
	void estimationLimitee(CapturedOutput journaux) throws Exception {
		for (int i = 0; i < 20; i++) {
			mvc.perform(estimer("33", null, null, "10.5.8.6")).andExpect(status().isOk());
		}
		mvc.perform(estimer("33", null, null, "10.5.8.6")).andExpect(status().isTooManyRequests());
		mvc.perform(simuler(VISITEUSE, "10.5.8.6")).andExpect(status().isTooManyRequests());
		assertThat(Journaux.sansHeure(journaux)).doesNotContain("250000", "20119.95", "15796");
	}

	@Test
	@DisplayName("CU-590 : simulation d'une cliente gardée avec ses frais et sa garantie, jamais la réponse sur le premier achat")
	void fraisEnregistres() throws Exception {
		Cookie session = new Cookie(ConnexionController.COOKIE_SESSION,
				connexion.connecter("TEST-CLIENTE-B", "Demo-Connexion1!", null).jetonSession());
		mvc.perform(simuler(CLIENTE, "10.5.8.7").cookie(session).content("""
				{"projet": {"typeBien": "ANCIEN", "usage": "RESIDENCE_PRINCIPALE", "prix": 250000, "fraisAgence": 5000,
				 "departement": "33", "proprietaireRecent": false, "apport": 43840.33}, "dureeAns": 20, "garantie": "HYPOTHEQUE"}"""))
				.andExpect(status().isOk()).andExpect(jsonPath("$.montant", is(230000.0)))
				.andExpect(jsonPath("$.taegPct", is(4.51))).andExpect(jsonPath("$.garanties", hasSize(2)));
		mvc.perform(simuler(CLIENTE, "10.5.8.7").cookie(session)).andExpect(status().isOk());

		var lignes = sql.queryForList("select * from credit.simulation_immobiliere order by id");
		assertThat(lignes.getFirst()).containsEntry("frais_achat", new BigDecimal("23840.33"))
				.containsEntry("frais_agence", new BigDecimal("5000.00")).containsEntry("frais_notaire", new BigDecimal("18840.33"))
				.containsEntry("frais_notaire_origine", "ESTIMES").containsEntry("departement", "33")
				.containsEntry("taux_taxes_pct", new BigDecimal("5.80665")).containsEntry("garantie", "HYPOTHEQUE")
				.containsEntry("frais_garantie", new BigDecimal("1840.00"));
		assertThat(lignes.getFirst().keySet()).noneMatch(c -> c.contains("proprietaire") || c.contains("premier"));
		assertThat(lignes.getLast()).containsEntry("frais_notaire_origine", "SAISIS").containsEntry("taux_taxes_pct", null)
				.containsEntry("garantie", "CAUTION");

		// Simulation d'avant ce lot : colonnes vides, toujours lisible.
		sql.update("update credit.simulation_immobiliere set frais_agence = null, frais_notaire = null, "
				+ "frais_notaire_origine = null, departement = null, taux_taxes_pct = null, garantie = null");
		assertThat(simulations.findAll()).hasSize(2);
	}

	@Test
	@DisplayName("CU-599 : page Découvrir sans session, exemple du jour ; barème périmé : aucun ancien exemple, une seule alerte")
	void decouvrir() throws Exception {
		mvc.perform(get("/decouverte-credit-immo")).andExpect(status().isOk())
				.andExpect(jsonPath("$.avertissement", is("Texte provisoire, à valider par la conformité")))
				.andExpect(jsonPath("$.versionDu", is("2026-12-24"))).andExpect(jsonPath("$.creeLe", is("2026-12-23")))
				.andExpect(jsonPath("$.informations", hasSize(12))).andExpect(jsonPath("$.exemple.mensualite", is(1240.99)))
				.andExpect(jsonPath("$.exemple.taegPct", is(4.58))).andExpect(jsonPath("$.exemple.coutTotal", is(101497.6)))
				.andExpect(jsonPath("$.exempleIndisponible", nullValue()));

		aujourdhui(LocalDate.of(2027, 1, 1));
		mvc.perform(get(VISITEUSE)).andExpect(status().isServiceUnavailable());
		for (int i = 0; i < 3; i++) {
			mvc.perform(get("/decouverte-credit-immo")).andExpect(status().isOk()).andExpect(jsonPath("$.exemple", nullValue()))
					.andExpect(jsonPath("$.creeLe", is("2027-01-01")))
					.andExpect(jsonPath("$.exempleIndisponible", is("L'exemple chiffré est momentanément indisponible.")));
		}
		assertThat(sql.queryForList("select message from alertes.journal where origine = 'Barèmes de crédit'", String.class))
				.hasSize(1);
	}

	@Test
	@DisplayName("Les 28 valeurs du 4e trimestre 2026, avec leur source et une date de fin pour chaque taux d'usure")
	void valeursDeDepart() throws Exception {
		mvc.perform(get("/test/baremes-credit")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(28)))
				.andExpect(jsonPath("$[0].type", is("USURE_CONSO_JUSQU_A_3000"))).andExpect(jsonPath("$[0].valeur", is(23.6)))
				.andExpect(jsonPath("$[1].valeur", is(15.76))).andExpect(jsonPath("$[2].valeur", is(8.56)))
				.andExpect(jsonPath("$[3].valeur", is(4.09))).andExpect(jsonPath("$[6].valeur", is(6.49)))
				.andExpect(jsonPath("$[0].source", containsString("Banque de France")))
				.andExpect(jsonPath("$[0].dateFin", is("2026-12-31")))
				.andExpect(jsonPath("$[7].source", containsString("provisoire")));
	}

}
