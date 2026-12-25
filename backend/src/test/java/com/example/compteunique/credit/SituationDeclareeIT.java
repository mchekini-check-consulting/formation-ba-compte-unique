package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.SessionSansMotDePasse;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.BanqueCliente.CompteBanque;
import com.example.compteunique.credit.BanqueCliente.CreditBanque;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.patrimoine.TypeProduit;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-602 contre un vrai PostgreSQL (migration V78) : exemples de la story, deux dossiers, deux onglets, confirmation,
// effacement à 12 mois et crédit à la consommation inchangé.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.date-metier-modifiable=true", "app.fonctionnalites.outils-test=true", "app.fonctionnalites.patrimoine=true",
		"app.fonctionnalites.simulateur-credit=true", "app.fonctionnalites.demande-credit-immo=true",
		"app.credit.effacement-dossiers-ms=3600000" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class SituationDeclareeIT {

	private static final String AUTO = """
			{"id": %s, "type": "AUTO", "mensualite": 200, "capitalRestant": 5317.42, "dateFin": "2028-06-30", "banque": "Banque Secrète", "solde": %s}""";
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private DateMetier dateMetier;

	@Autowired
	private ApplicationContext application;

	@Autowired
	private EffacementDossiersImmobiliers effacement;

	@Autowired
	private JdbcTemplate sql;

	@MockitoSpyBean
	private BanqueCliente banque;

	private Cookie cliente;

	private record Reponse(int statut, String corps) {

		<T> T lire(String chemin) {
			return JsonPath.read(corps, chemin);
		}

		BigDecimal nombre(String chemin) {
			Object valeur = lire(chemin);
			return valeur == null ? null : new BigDecimal(valeur.toString());
		}

	}

	@BeforeEach
	void contexte() {
		sql.update("delete from credit.dossier_immobilier");
		sql.update("delete from credit.situation_declaree");
		sql.update("delete from credit.situation_financiere");
		le(JOUR);
	}

	private void le(LocalDate jour) {
		dateMetier.changer(jour.atTime(10, 0), "Test CU-602");
		cliente = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-A");
	}

	private Reponse envoyer(MockHttpServletRequestBuilder demande, String json) throws Exception {
		var r = mvc.perform(demande.cookie(cliente).contentType(MediaType.APPLICATION_JSON).content(json)).andReturn().getResponse();
		return new Reponse(r.getStatus(), r.getContentAsString(StandardCharsets.UTF_8));
	}

	private Reponse ok(MockHttpServletRequestBuilder demande, String json) throws Exception {
		Reponse r = envoyer(demande, json);
		assertThat(r.statut()).as(r.corps()).isLessThan(300);
		return r;
	}

	private static String url(int id) {
		return "/dossiers-credit-immo/" + id;
	}

	private int dossier(String usage) throws Exception {
		int id = ok(post("/dossiers-credit-immo"), "{\"autreProjet\": true}").lire("$.id");
		ok(put(url(id) + "/projet"), """
				{"version": 1, "bien": {"avancement": "JE_CHERCHE", "natureBien": "ANCIEN", "usage": "%s", "departement": "33"}}""".formatted(usage));
		ok(put(url(id) + "/cout"), "{\"version\": 2, \"cout\": {\"prix\": 250000, \"fraisNotaire\": 20120}}");
		ok(put(url(id) + "/financement"), "{\"version\": 3, \"apport\": 70120, \"origines\": [\"EPARGNE\"], \"dureeAns\": 20}");
		return id;
	}

	/** Versions du dossier et de la situation, à renvoyer avec chaque déclaration. */
	private String versions(int id) throws Exception {
		return "\"version\": " + ok(get(url(id)), "").lire("$.version") + ", \"versionSituation\": "
				+ ok(get(url(id) + "/situation"), "").lire("$.version");
	}

	private Reponse revenus(int id, String suite) throws Exception {
		return envoyer(put(url(id) + "/situation/revenus"), "{" + versions(id)
				+ ", \"salaires\": [{\"montant\": 4500, \"contrat\": \"CDI\", \"debut\": \"2019-09-02\"}]" + suite + "}");
	}

	private Reponse charges(int id, String credits, String suite) throws Exception {
		return envoyer(put(url(id) + "/situation/charges"), "{" + versions(id) + ", \"credits\": [" + credits + "]" + suite + "}");
	}

	private Reponse epargne(int id, String epargnes, String comptes) throws Exception {
		return envoyer(put(url(id) + "/situation/epargne"), "{" + versions(id) + ", \"adultes\": 2, \"enfants\": 1, \"epargnes\": ["
				+ epargnes + "], \"comptes\": [" + comptes + "]}");
	}

	private Reponse confirmer(int id) throws Exception {
		return envoyer(post(url(id) + "/confirmation"), "{" + versions(id) + ", \"exact\": true}");
	}

	private BigDecimal effort(int id) throws Exception {
		return ok(get(url(id) + "/situation"), "").nombre("$.calcul.tauxEffortPct");
	}

	private int creditId(int id) throws Exception {
		return ok(get(url(id) + "/situation"), "").lire("$.charges.credits[0].id");
	}

	private int nombre(String table) {
		return sql.queryForObject("select count(*) from credit." + table, Integer.class);
	}

	@Test
	@DisplayName("Exemples : 32,02 %, loyers reçus 29,29 %, loyer actuel 32,02 % ou 52,02 %, pension 34,31 %, crédit soldé 27,58 %")
	void exemples(CapturedOutput journaux) throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		assertThat(revenus(id, "").nombre("$.situation.calcul.tauxEffortPct")).isNull();
		Reponse r = charges(id, AUTO.formatted(null, false), "");
		assertThat(r.nombre("$.situation.calcul.mensualite")).isEqualByComparingTo("1240.99");
		assertThat(r.nombre("$.situation.calcul.tauxEffortPct")).isEqualByComparingTo("32.02");

		assertThat(revenus(id, ", \"loyersRecus\": 600").nombre("$.situation.calcul.loyersComptes")).isEqualByComparingTo("420");
		assertThat(effort(id)).isEqualByComparingTo("29.29");
		revenus(id, "");

		int credit = creditId(id);
		assertThat(charges(id, AUTO.formatted(credit, false), ", \"loyerActuel\": 900").nombre("$.situation.calcul.tauxEffortPct"))
				.isEqualByComparingTo("32.02");
		int secondaire = dossier("RESIDENCE_SECONDAIRE");
		assertThat(effort(secondaire)).isEqualByComparingTo("52.02");
		assertThat(ok(get(url(secondaire) + "/situation"), "").<String>lire("$.messageEffort")).contains("35").contains("continuer")
				.doesNotContainIgnoringCase("refus");

		assertThat(charges(id, AUTO.formatted(credit, false), ", \"pensionVersee\": 300").nombre("$.situation.calcul.tauxEffortPct"))
				.isEqualByComparingTo("34.31");
		assertThat(charges(id, AUTO.formatted(credit, true), "").nombre("$.situation.calcul.tauxEffortPct"))
				.isEqualByComparingTo("27.58");
		assertThat(Journaux.sansHeure(journaux)).doesNotContain("Secrète", "5317", "4500", "1240.99", "27.58", "2028-06-30");
	}

	@Test
	@DisplayName("Primes sur 2 ans et activité sur 3 ans : 200 € et 3 000 € par mois ; hors de ces années, montant ou date faux : erreurs par champ")
	void revenusAnnuels() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		Reponse r = revenus(id, """
				, "primes": {"2025": 3000, "2024": 1800}, "independant": {"2025": 30000, "2024": 36000, "2023": 42000}, "pensionsRecues": 150""");
		assertThat(r.nombre("$.situation.calcul.primes")).isEqualByComparingTo("200");
		assertThat(r.nombre("$.situation.calcul.independant")).isEqualByComparingTo("3000");
		assertThat(r.nombre("$.situation.calcul.revenus")).isEqualByComparingTo("7850");
		assertThat(r.<Boolean>lire("$.situation.calcul.primesAEtudier")).isFalse();
		assertThat(revenus(id, ", \"primes\": {\"2025\": 3000}").<Boolean>lire("$.situation.calcul.primesAEtudier")).isTrue();

		Reponse refus = envoyer(put(url(id) + "/situation/revenus"), "{" + versions(id) + """
				, "salaires": [{"montant": 0, "debut": "2027-01-01"}, {"montant": 10.123, "contrat": "CDD"}],
				 "primes": {"2026": 1, "2025": 1.234}, "independant": {"2022": 5}, "loyersRecus": -1}""");
		assertThat(refus.statut()).isEqualTo(400);
		assertThat(refus.<Map<String, String>>lire("$.champs")).containsOnlyKeys("salaires-0-montant", "salaires-0-contrat",
				"salaires-0-debut", "salaires-1-montant", "salaires-1-debut", "primes-2026", "primes-2025", "independant-2022", "loyersRecus");
	}

	@Test
	@DisplayName("Crédits : erreurs par champ, « Je n'ai aucun crédit » ; fin avant le premier remboursement : signalé et compté")
	void credits() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		assertThat(charges(id, "", "").<Map<String, String>>lire("$.champs")).containsOnlyKeys("credits");
		assertThat(charges(id, AUTO.formatted(null, true), ", \"aucunCredit\": true").<Map<String, String>>lire("$.champs")).containsOnlyKeys("credits");
		assertThat(charges(id, "{\"dateFin\": \"2026-12-23\", \"banque\": \"" + "x".repeat(101) + "\"}", ", \"loyerActuel\": -5")
				.<Map<String, String>>lire("$.champs")).containsOnlyKeys("credits-0-type", "credits-0-mensualite",
						"credits-0-capitalRestant", "credits-0-dateFin", "credits-0-banque", "credits-0-solde", "loyerActuel");
		revenus(id, "");
		assertThat(charges(id, "", ", \"aucunCredit\": true").nombre("$.situation.calcul.tauxEffortPct")).isEqualByComparingTo("27.58");

		String jusquAu = AUTO.replace("2028-06-30", "%s");
		Reponse r = charges(id, jusquAu.formatted(null, "2027-04-23", false) + "," + jusquAu.formatted(null, "2027-04-24", false), "");
		assertThat(r.<List<Boolean>>lire("$.situation.charges.credits[*].finitAvant")).containsExactly(true, false);
		assertThat(r.nombre("$.situation.calcul.credits")).isEqualByComparingTo("400");
		assertThat(r.<String>lire("$.situation.premierRemboursement")).isEqualTo("2027-04-24");
	}

	@Test
	@DisplayName("Crédit signé chez nous : affiché et compté une fois ; lecture en échec : message, la déclaration est enregistrée")
	void creditSigne() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		doReturn(new Banque(List.of(), List.of(new CreditBanque("12", new BigDecimal("10000"), new BigDecimal("193.51"))), Set.of()))
				.when(banque).lire(any());
		revenus(id, "");
		Reponse r = charges(id, AUTO.formatted(null, false), "");
		assertThat(r.nombre("$.situation.calcul.credits")).isEqualByComparingTo("393.51");
		assertThat(r.<List<Object>>lire("$.situation.creditsBanque")).hasSize(1);
		assertThat(r.<List<Object>>lire("$.situation.charges.credits")).hasSize(1);
		assertThat(r.<String>lire("$.situation.messageCredits")).isNull();
		assertThat(nombre("credit_declare")).isEqualTo(1);

		doReturn(Banque.ILLISIBLE).when(banque).lire(any());
		r = charges(id, AUTO.formatted(creditId(id), true), "");
		assertThat(r.statut()).isEqualTo(200);
		assertThat(r.<String>lire("$.situation.messageCredits")).contains("Vous pouvez continuer");
		assertThat(r.<String>lire("$.situation.messageComptes")).contains("Vous pouvez continuer");
	}

	@Test
	@DisplayName("Deux dossiers : crédit soldé et épargne utilisée dans l'un ne changent pas l'autre ; nouveau crédit : compté et question posée")
	void deuxDossiers() throws Exception {
		int un = dossier("RESIDENCE_PRINCIPALE");
		revenus(un, "");
		charges(un, AUTO.formatted(null, false), "");
		epargne(un, "{\"type\": \"LIVRET\", \"montant\": 10000, \"utilise\": 0}", "");
		int credit = creditId(un);
		int epargne = ok(get(url(un) + "/situation"), "").lire("$.epargne.epargnes[0].id");

		int deux = dossier("RESIDENCE_PRINCIPALE");
		Reponse avant = ok(get(url(deux) + "/situation"), "");
		assertThat(avant.<Object>lire("$.charges.credits[0].solde")).isNull();
		assertThat(avant.nombre("$.calcul.tauxEffortPct")).isEqualByComparingTo("32.02");
		assertThat(ok(get(url(deux)), "").<List<String>>lire("$.aCompleter")).containsExactly("CHARGES");
		assertThat(confirmer(deux).statut()).isEqualTo(409);

		assertThat(confirmer(un).statut()).isEqualTo(200);
		charges(deux, AUTO.formatted(credit, true), "");
		epargne(deux, "{\"id\": " + epargne + ", \"type\": \"LIVRET\", \"montant\": 10000, \"utilise\": 4000}", "");
		assertThat(effort(deux)).isEqualByComparingTo("27.58");
		assertThat(effort(un)).isEqualByComparingTo("32.02");
		assertThat(ok(get(url(un) + "/situation"), "").nombre("$.epargne.epargnes[0].utilise")).isZero();
		// Réponses propres au projet 2 : la confirmation du projet 1 reste valable.
		assertThat(ok(get(url(un)), "").<String>lire("$.confirmeLe")).isNotNull();

		// Crédit retiré depuis le dossier 1 : il disparaît aussi du dossier 2, sans erreur.
		assertThat(charges(un, "", ", \"aucunCredit\": true").statut()).isEqualTo(200);
		assertThat(nombre("credit_dossier")).isZero();
		assertThat(effort(deux)).isEqualByComparingTo("27.58");
	}

	@Test
	@DisplayName("Confirmation datée ; situation changée depuis un autre dossier, ou projet changé : à refaire ; dossier toujours en préparation")
	void confirmation() throws Exception {
		int un = dossier("RESIDENCE_PRINCIPALE");
		revenus(un, "");
		charges(un, "", ", \"aucunCredit\": true");
		epargne(un, "", "");
		int deux = dossier("RESIDENCE_PRINCIPALE");
		for (int id : new int[] { un, deux }) {
			Reponse r = confirmer(id);
			assertThat(r.<String>lire("$.dossier.confirmeLe")).startsWith("2026-12-24");
			assertThat(r.<String>lire("$.dossier.statut")).isEqualTo("EN_PREPARATION");
		}
		revenus(un, ", \"pensionsRecues\": 100");
		for (int id : new int[] { un, deux }) {
			Reponse r = ok(get(url(id)), "");
			assertThat(r.<Object>lire("$.confirmeLe")).isNull();
			assertThat(r.<Boolean>lire("$.confirmationARefaire")).isTrue();
		}
		confirmer(deux);
		ok(put(url(deux) + "/financement"), "{\"version\": " + ok(get(url(deux)), "").lire("$.version") + ", \"apport\": 0, \"dureeAns\": 25}");
		assertThat(ok(get(url(deux)), "").<Boolean>lire("$.confirmationARefaire")).isTrue();
	}

	@Test
	@DisplayName("Situation modifiée dans deux onglets, depuis deux dossiers : message, rien n'est écrasé")
	void deuxOnglets() throws Exception {
		int un = dossier("RESIDENCE_PRINCIPALE");
		int deux = dossier("RESIDENCE_PRINCIPALE");
		String lues = versions(deux);
		revenus(un, "");
		Reponse r = envoyer(put(url(deux) + "/situation/revenus"), "{" + lues + ", \"pensionsRecues\": 9}");
		assertThat(r.statut()).isEqualTo(412);
		assertThat(r.<String>lire("$.message")).contains("autre onglet");
		assertThat(ok(get(url(deux) + "/situation"), "").nombre("$.revenus.salaires[0].montant")).isEqualByComparingTo("4500");
		// Crédit inconnu (retiré ailleurs, ou d'une autre cliente) : même message.
		assertThat(charges(un, AUTO.formatted(999_999, true), "").statut()).isEqualTo(412);
		assertThat(epargne(un, "{\"id\": 999999, \"type\": \"LIVRET\", \"montant\": 1}", "").statut()).isEqualTo(412);
	}

	@Test
	@DisplayName("Comptes de la banque : jamais plus que le solde ; PER pour une résidence principale seulement ; aucun mouvement d'argent")
	void epargneEtComptes() throws Exception {
		long soldes = sql.queryForObject("select sum(solde_centimes) from compte", Long.class);
		int id = dossier("RESIDENCE_PRINCIPALE");
		String cle = ok(get(url(id) + "/situation"), "").lire("$.epargne.comptes[0].cle");
		String utiliser = "{\"cle\": \"%s\", \"utilise\": %s}";
		assertThat(epargne(id, "", utiliser.formatted(cle, "1240.50")).nombre("$.situation.epargne.comptes[0].utilise")).isEqualByComparingTo("1240.50");
		assertThat(epargne(id, "", utiliser.formatted(cle, "1240.51")).<Map<String, String>>lire("$.champs")).containsValue(SituationsDeclarees.SOLDE);
		assertThat(epargne(id, "", utiliser.formatted("LIVRET_A:x", "1")).<Map<String, String>>lire("$.champs")).containsValue(SituationsDeclarees.COMPTE);
		assertThat(epargne(id, "{\"montant\": 5, \"utilise\": 6}", "").<Map<String, String>>lire("$.champs"))
				.containsOnlyKeys("epargnes-0-type", "epargnes-0-utilise");
		assertThat(envoyer(put(url(id) + "/situation/epargne"), "{" + versions(id) + ", \"adultes\": 0}").<Map<String, String>>lire("$.champs"))
				.containsOnlyKeys("adultes", "enfants");

		// Compte illisible : le montant choisi est gardé.
		doReturn(Banque.ILLISIBLE).when(banque).lire(any());
		assertThat(epargne(id, "{\"type\": \"PER\", \"montant\": 8000, \"utilise\": 3000}", "").statut()).isEqualTo(200);
		assertThat(nombre("compte_dossier")).isEqualTo(1);

		doReturn(new Banque(List.of(new CompteBanque("PER:1", TypeProduit.PER, "PER-1", new BigDecimal("500")),
				new CompteBanque(cle, TypeProduit.COMPTE_COURANT, "FR", new BigDecimal("100"))), List.of(), Set.of())).when(banque).lire(any());
		revenus(id, "");
		charges(id, "", ", \"aucunCredit\": true");
		assertThat(confirmer(id).<String>lire("$.message")).contains("solde").contains("a baissé");

		int secondaire = dossier("RESIDENCE_SECONDAIRE");
		Reponse s = ok(get(url(secondaire) + "/situation"), "");
		assertThat(s.<List<Object>>lire("$.epargne.epargnes")).isEmpty();
		assertThat(s.<List<String>>lire("$.epargne.comptes[*].type")).containsExactly("COMPTE_COURANT");
		assertThat(epargne(secondaire, "{\"type\": \"PER\", \"montant\": 1}", utiliser.formatted("PER:1", "1")).<Map<String, String>>lire("$.champs"))
				.containsEntry("epargnes-0-type", SituationsDeclarees.PER).containsEntry("comptes-PER:1", SituationsDeclarees.PER);
		// Le PER déclaré pour la résidence principale n'est pas perdu.
		assertThat(epargne(secondaire, "", "").statut()).isEqualTo(200);
		assertThat(nombre("epargne_declaree")).isEqualTo(1);
		assertThat(sql.queryForObject("select sum(solde_centimes) from compte", Long.class)).isEqualTo(soldes);
	}

	@Test
	@DisplayName("Revenus à zéro ou barème périmé : « À calculer », saisie enregistrée")
	void aCalculer() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		envoyer(put(url(id) + "/situation/revenus"), "{" + versions(id) + "}");
		Reponse r = charges(id, "", ", \"aucunCredit\": true");
		assertThat(r.nombre("$.situation.calcul.tauxEffortPct")).isNull();
		assertThat(r.<String>lire("$.situation.aCalculer")).contains("supérieurs à 0 €");
		// Taux d'usure non publiés après le 31/12/2026.
		le(LocalDate.of(2027, 1, 5));
		r = revenus(id, "");
		assertThat(r.statut()).isEqualTo(200);
		assertThat(r.nombre("$.situation.calcul.tauxEffortPct")).isNull();
		assertThat(r.<String>lire("$.situation.aCalculer")).contains("taux du jour");
		assertThat(r.nombre("$.situation.calcul.salaires")).isEqualByComparingTo("4500");
	}

	@Test
	@DisplayName("12 mois : reprise la veille, à vérifier ensuite ; une partie enregistrée ne rajeunit pas les autres")
	void douzeMois() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		revenus(id, "");
		charges(id, "", ", \"aucunCredit\": true");
		epargne(id, "", "");
		le(LocalDate.of(2027, 12, 23));
		assertThat(ok(get(url(id)), "").<List<String>>lire("$.aCompleter")).isEmpty();
		le(LocalDate.of(2027, 12, 24));
		Reponse r = ok(get(url(id) + "/situation"), "");
		assertThat(r.<Boolean>lire("$.revenus.declaration.aVerifier")).isTrue();
		assertThat(r.nombre("$.revenus.salaires[0].montant")).isEqualByComparingTo("4500");
		revenus(id, "");
		assertThat(ok(get(url(id)), "").<List<String>>lire("$.aCompleter")).containsExactly("CHARGES", "EPARGNE");
	}

	@Test
	@DisplayName("Sans dossier, situation gardée la veille des 12 mois puis effacée ; avec un dossier en cours, jamais")
	void effacement() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		revenus(id, "");
		charges(id, AUTO.formatted(null, true), "");
		assertThat(ok(get(url(id)), "").<String>lire("$.messageSuppression")).contains("24/12/2027");
		sql.update("update credit.dossier_immobilier set efface_le = date '2030-01-01'");
		le(LocalDate.of(2027, 12, 30));
		effacement.verifier();
		assertThat(nombre("situation_declaree")).isEqualTo(1);

		ok(delete(url(id)), "");
		assertThat(nombre("situation_declaree")).isEqualTo(1);
		le(LocalDate.of(2027, 12, 23));
		effacement.verifier();
		assertThat(nombre("situation_declaree")).isEqualTo(1);
		le(LocalDate.of(2027, 12, 24));
		effacement.verifier();
		for (String table : List.of("situation_declaree", "salaire_declare", "credit_declare", "credit_dossier")) {
			assertThat(nombre(table)).as(table).isZero();
		}
	}

	@Test
	@DisplayName("Crédit à la consommation : sa déclaration et son calcul ne changent pas ; ses 3 totaux sont un simple rappel")
	void creditConsoInchange() throws Exception {
		ok(put("/situation-financiere"), "{\"revenusNets\": 3200, \"loyerOuCreditImmobilier\": 700, \"creditsEnCours\": 150}");
		String situation = ok(get("/situation-financiere"), "").corps();
		String simulation = "{\"montant\": 10000, \"dureeMois\": 60}";
		Map<String, Object> calcul = montantsTauxDuree(ok(post("/simulateur-credit/simulations"), simulation));
		int id = dossier("RESIDENCE_PRINCIPALE");
		Reponse r = ok(get(url(id) + "/situation"), "");
		assertThat(r.nombre("$.rappelConso.revenusNets")).isEqualByComparingTo("3200");
		assertThat(r.<String>lire("$.rappelConso.declareeLe")).startsWith("2026-12-24");
		assertThat(r.nombre("$.calcul.revenus")).isZero();
		assertThat(r.nombre("$.calcul.tauxEffortPct")).isNull();

		assertThat(revenus(id, "").<Object>lire("$.situation.rappelConso")).isNull();
		charges(id, AUTO.formatted(null, false), ", \"loyerActuel\": 900");
		epargne(id, "", "");
		confirmer(id);
		assertThat(nombre("situation_financiere")).isEqualTo(1);
		assertThat(ok(get("/situation-financiere"), "").corps()).isEqualTo(situation);
		assertThat(montantsTauxDuree(ok(post("/simulateur-credit/simulations"), simulation))).isEqualTo(calcul);
	}

	/** Le numéro et l'heure de la simulation changent à chaque appel : seuls les montants, les taux et la durée sont comparés. */
	private static Map<String, Object> montantsTauxDuree(Reponse simulation) {
		Map<String, Object> valeurs = new HashMap<>(simulation.<Map<String, Object>>lire("$"));
		Set<String> comparees = Set.of("montant", "dureeMois", "tauxNominalPct", "tauxAssurancePct", "mensualite",
				"mensualiteHorsAssurance", "assuranceMensuelle", "taegPct", "coutTotal", "montantTotalDu", "tauxEndettementPct",
				"seuilEndettementPct");
		assertThat(valeurs).containsKeys(comparees.toArray(String[]::new));
		valeurs.keySet().retainAll(comparees);
		return valeurs;
	}

	@Test
	@DisplayName("Autre cliente : « introuvable » pour la situation d'un dossier ; compte clôturé : lecture seulement")
	void acces() throws Exception {
		int id = dossier("RESIDENCE_PRINCIPALE");
		revenus(id, "");
		String versions = versions(id);
		cliente = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-B");
		for (var demande : List.of(get(url(id) + "/situation"), put(url(id) + "/situation/revenus"), put(url(id) + "/situation/charges"),
				put(url(id) + "/situation/epargne"), post(url(id) + "/confirmation"))) {
			Reponse r = envoyer(demande, "{" + versions + "}");
			assertThat(r.statut()).isEqualTo(404);
			assertThat(r.<String>lire("$.message")).isEqualTo("Dossier introuvable");
		}
		sql.update("update credit.dossier_immobilier set customer_id = (select customer_id from compte where statut = 'CLOTURE')");
		cliente = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-CLOTURE");
		assertThat(envoyer(get(url(id) + "/situation"), "").statut()).isEqualTo(200);
		assertThat(envoyer(put(url(id) + "/situation/revenus"), "{" + versions + "}").statut()).isEqualTo(409);
	}

}
