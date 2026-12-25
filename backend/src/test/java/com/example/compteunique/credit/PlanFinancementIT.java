package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.SessionSansMotDePasse;
import com.example.compteunique.datemetier.DateMetier;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-605 contre un vrai PostgreSQL : migration V81, vrais barèmes de la V73, accès, deux onglets, taux périmés et effacement.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.date-metier-modifiable=true", "app.fonctionnalites.outils-test=true",
		"app.fonctionnalites.demande-credit-immo=true", "app.credit.effacement-dossiers-ms=3600000" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class PlanFinancementIT {

	private static final String DOSSIERS = "/dossiers-credit-immo";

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

	private Cookie cliente;

	private record Reponse(int statut, String corps) {

		<T> T lire(String chemin) {
			return JsonPath.read(corps, chemin);
		}

		BigDecimal nombre(String chemin) {
			return new BigDecimal(lire(chemin).toString());
		}

	}

	@BeforeEach
	void contexte() {
		sql.update("delete from credit.dossier_immobilier");
		sql.update("delete from credit.situation_declaree");
		le(LocalDate.of(2026, 12, 25));
		cliente = session("TEST-CLIENTE-B");
	}

	private void le(LocalDate jour) {
		dateMetier.changer(jour.atTime(10, 0), "Test CU-605");
	}

	private Cookie session(String identifiant) {
		return SessionSansMotDePasse.ouvrir(application, identifiant);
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
		return DOSSIERS + "/" + id;
	}

	private String versions(int id) throws Exception {
		return "\"version\": " + ok(get(url(id)), "").lire("$.version") + ", \"versionSituation\": "
				+ ok(get(url(id) + "/situation"), "").lire("$.version");
	}

	/** L'exemple du PO, pour un bien neuf, avec des revenus de 4 500 €, confirmé. */
	private int dossierConfirme() throws Exception {
		int id = ok(post(DOSSIERS), "{}").lire("$.id");
		ok(put(url(id) + "/projet"),
				"{\"version\": 1, \"bien\": {\"avancement\": \"JE_CHERCHE\", \"natureBien\": \"NEUF\", \"usage\": \"RESIDENCE_PRINCIPALE\"}}");
		cout(id, 250000);
		ok(put(url(id) + "/financement"), "{\"version\": 3, \"apport\": 73780, \"origines\": [\"EPARGNE\"], \"dureeAns\": 20}");
		ok(put(url(id) + "/situation/revenus"), "{" + versions(id)
				+ ", \"salaires\": [{\"montant\": 4500, \"contrat\": \"CDI\", \"debut\": \"2019-09-02\"}]}");
		ok(put(url(id) + "/situation/charges"), "{" + versions(id) + ", \"aucunCredit\": true}");
		ok(put(url(id) + "/situation/epargne"), "{" + versions(id) + ", \"adultes\": 1, \"enfants\": 0}");
		confirmer(id);
		return id;
	}

	private void cout(int id, int prix) throws Exception {
		ok(put(url(id) + "/cout"), "{\"version\": " + ok(get(url(id)), "").lire("$.version") + ", \"cout\": {\"prix\": " + prix
				+ ", \"fraisAgence\": 5000, \"fraisNotaire\": 18780}}");
	}

	private void confirmer(int id) throws Exception {
		ok(post(url(id) + "/confirmation"), "{" + versions(id) + ", \"exact\": true}");
	}

	private Reponse choisir(int id, int duree, int decalage) throws Exception {
		return ok(put(url(id) + "/plan"), "{\"version\": " + ok(get(url(id)), "").lire("$.version") + ", \"dureeAns\": " + duree
				+ ", \"decalageMois\": " + decalage + ", \"jourPrelevement\": 10}");
	}

	private static String validation(Reponse vue) {
		return "{\"version\": " + vue.lire("$.dossier.version") + ", \"mensualite\": " + vue.lire("$.plan.plan.mensualite")
				+ ", \"coutTotal\": " + vue.lire("$.plan.plan.coutTotal") + ", \"taegPct\": " + vue.lire("$.plan.plan.taegPct") + "}";
	}

	private Reponse valider(int id) throws Exception {
		return ok(post(url(id) + "/plan/validation"), validation(ok(get(url(id) + "/plan"), "")));
	}

	private int plansEnBase() {
		return sql.queryForObject("select count(*) from credit.plan_financement", Integer.class);
	}

	@Test
	@DisplayName("Parcours avec les barèmes de la V73 : choix, validation, prix changé, nouvelle validation ; aucun montant dans les journaux")
	void parcours(CapturedOutput journaux) throws Exception {
		int id = dossierConfirme();
		Reponse r = choisir(id, 20, 24);
		assertThat(r.nombre("$.plan.plan.mensualitePendant")).isEqualByComparingTo("700");
		assertThat(r.nombre("$.plan.plan.mensualite")).isEqualByComparingTo("1251.45");
		assertThat(r.nombre("$.plan.plan.coutTotal")).isEqualByComparingTo("120808");
		assertThat(r.nombre("$.plan.plan.taegPct")).isEqualByComparingTo("4.62");
		assertThat(r.nombre("$.plan.plan.coutProjet")).isEqualByComparingTo("273780");
		assertThat(r.nombre("$.plan.plan.aPrevoir")).isEqualByComparingTo("77440");
		assertThat(r.nombre("$.plan.tauxEffortPct")).isEqualByComparingTo("27.81");
		assertThat(r.<Object>lire("$.plan.valide")).isNull();
		assertThat(valider(id).<List<String>>lire("$.plan.valide.aRevalider")).isEmpty();
		// Relu en base : le plan validé est bien celui du jour, au centime.
		Reponse relu = ok(get(url(id) + "/plan"), "");
		assertThat(relu.<List<String>>lire("$.plan.valide.aRevalider")).isEmpty();
		assertThat(relu.<String>lire("$.plan.valide.le")).startsWith("2026-12-25T10:00");
		assertThat(relu.<String>lire("$.dossier.confirmeLe")).isNotNull();

		cout(id, 260000);
		assertThat(ok(get(url(id) + "/plan"), "").<String>lire("$.plan.lecture")).contains("à refaire");
		confirmer(id);
		assertThat(ok(get(url(id) + "/plan"), "").<List<String>>lire("$.plan.valide.aRevalider"))
				.containsExactly("Les coûts de votre projet ont changé.");
		assertThat(valider(id).nombre("$.plan.valide.contenu.prix")).isEqualByComparingTo("260000");
		assertThat(plansEnBase()).isEqualTo(1);
		assertThat(Journaux.sansHeure(journaux)).contains("plan de financement validé").doesNotContain("273780", "200000", "73780",
				"1251.45", "120808", "77440", "27.81", "4500");
	}

	@Test
	@DisplayName("Sans session : 401 ; dossier d'une autre cliente ou inconnu : « introuvable » pour lire, choisir et valider")
	void acces() throws Exception {
		int id = dossierConfirme();
		Reponse vue = choisir(id, 20, 0);
		assertThat(mvc.perform(get(url(id) + "/plan")).andReturn().getResponse().getStatus()).isEqualTo(401);
		cliente = session("TEST-CLIENTE-A");
		for (int numero : new int[] { id, 999_999 }) {
			for (Reponse r : List.of(envoyer(get(url(numero) + "/plan"), ""),
					envoyer(put(url(numero) + "/plan"), "{\"version\": 1, \"dureeAns\": 25, \"decalageMois\": 0}"),
					envoyer(post(url(numero) + "/plan/validation"), validation(vue)))) {
				assertThat(r.statut()).isEqualTo(404);
				assertThat(r.<String>lire("$.message")).isEqualTo("Dossier introuvable");
			}
		}
		assertThat(plansEnBase()).isZero();
	}

	@Test
	@DisplayName("Deux onglets en même temps : une seule validation passe, les autres reçoivent le message habituel")
	void deuxOnglets() throws Exception {
		int id = dossierConfirme();
		String corps = validation(choisir(id, 20, 0));
		Callable<Integer> onglet = () -> envoyer(post(url(id) + "/plan/validation"), corps).statut();
		try (var ensemble = Executors.newFixedThreadPool(3)) {
			List<Integer> statuts = ensemble.invokeAll(List.of(onglet, onglet, onglet)).stream().map(f -> {
				try {
					return f.get();
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}).sorted().toList();
			assertThat(statuts).containsExactly(200, 412, 412);
		}
	}

	@Test
	@DisplayName("Taux d'usure terminés au 01/01/2027 : aucun calcul ni validation ; le plan validé reste « Validé » et visible")
	void tauxPerimes() throws Exception {
		int id = dossierConfirme();
		String corps = validation(choisir(id, 20, 0));
		valider(id);
		le(LocalDate.of(2027, 1, 1));
		cliente = session("TEST-CLIENTE-B");
		Reponse r = ok(get(url(id) + "/plan"), "");
		assertThat(r.<Object>lire("$.plan.plan")).isNull();
		assertThat(r.<String>lire("$.plan.indisponible")).contains("taux du jour");
		assertThat(r.<List<String>>lire("$.plan.valide.aRevalider")).isEmpty();
		assertThat(r.nombre("$.plan.valide.contenu.mensualite")).isEqualByComparingTo("1240.99");
		String version = "{\"version\": " + r.lire("$.dossier.version");
		assertThat(envoyer(put(url(id) + "/plan"), version + ", \"dureeAns\": 25, \"decalageMois\": 0}").statut()).isEqualTo(409);
		assertThat(envoyer(post(url(id) + "/plan/validation"), version + corps.substring(corps.indexOf(','))).statut()).isEqualTo(409);
	}

	@Test
	@DisplayName("Compte clôturé : plan lisible, ni changé ni validé")
	void compteCloture() throws Exception {
		int id = dossierConfirme();
		String corps = validation(choisir(id, 20, 0));
		sql.update("update credit.dossier_immobilier set customer_id = (select customer_id from compte where statut = 'CLOTURE')");
		cliente = session("TEST-CLIENTE-CLOTURE");
		assertThat(ok(get(url(id) + "/plan"), "").nombre("$.plan.plan.montant")).isEqualByComparingTo("200000");
		assertThat(envoyer(put(url(id) + "/plan"), corps).statut()).isEqualTo(409);
		assertThat(envoyer(post(url(id) + "/plan/validation"), corps).statut()).isEqualTo(409);
	}

	@Test
	@DisplayName("Valider repousse l'effacement à 6 mois ; le plan est effacé avec le dossier, le jour dit ou à la demande")
	void effacement() throws Exception {
		int id = dossierConfirme();
		choisir(id, 20, 0);
		le(LocalDate.of(2026, 12, 30));
		assertThat(valider(id).<String>lire("$.dossier.effaceLe")).isEqualTo("2027-06-30");
		le(LocalDate.of(2027, 6, 29));
		effacement.verifier();
		assertThat(plansEnBase()).isEqualTo(1);
		le(LocalDate.of(2027, 6, 30));
		effacement.verifier();
		assertThat(plansEnBase()).isZero();

		le(LocalDate.of(2026, 12, 25));
		cliente = session("TEST-CLIENTE-B");
		sql.update("delete from credit.situation_declaree");
		int autre = dossierConfirme();
		choisir(autre, 20, 0);
		valider(autre);
		ok(delete(url(autre)), "");
		assertThat(plansEnBase()).isZero();
	}

}
