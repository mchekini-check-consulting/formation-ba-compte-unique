package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.SessionSansMotDePasse;
import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;
import com.example.compteunique.datemetier.DateMetier;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-606 contre un vrai PostgreSQL : migration V82, vrais barèmes, accès, double clic, contrat chiffré, journaux et effacement.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.date-metier-modifiable=true", "app.fonctionnalites.outils-test=true",
		"app.fonctionnalites.demande-credit-immo=true", "app.fonctionnalites.simulateur-credit-immo=true",
		"app.credit.effacement-dossiers-ms=3600000", "app.documents.cle-test=cle-fictive", "app.documents.antivirus-simule=true",
		"app.documents.limite-totale-mo=50" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class AssuranceEmprunteurIT {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 25);
	private static final String CLIENTE = "TEST-CLIENTE-A";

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
	private AssurancesEmprunteur assurances;

	@Autowired
	private CompteService comptes;

	@Autowired
	private JdbcTemplate sql;

	@MockitoBean
	private Assureur assureur;

	private Cookie cliente;

	private record Retour(int statut, String corps) {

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
		sql.update("delete from credit.acces_document");
		sql.update("delete from message_test");
		dateMetier.changer(JOUR.atTime(10, 0), "Test CU-606");
		cliente = SessionSansMotDePasse.ouvrir(application, CLIENTE);
	}

	private Retour appeler(AbstractMockHttpServletRequestBuilder<?> demande) throws Exception {
		var r = mvc.perform(demande.cookie(cliente)).andReturn().getResponse();
		return new Retour(r.getStatus(), r.getContentAsString(StandardCharsets.UTF_8));
	}

	private Retour envoyer(MockHttpServletRequestBuilder demande, String json) throws Exception {
		return appeler(demande.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private Retour ok(MockHttpServletRequestBuilder demande, String json) throws Exception {
		return ok(envoyer(demande, json));
	}

	private static Retour ok(Retour r) {
		assertThat(r.statut()).as(r.corps()).isLessThan(300);
		return r;
	}

	private static String url(int id) {
		return "/dossiers-credit-immo/" + id;
	}

	private String version(int id) throws Exception {
		return "\"version\": " + ok(get(url(id)), "").lire("$.version");
	}

	private String versions(int id) throws Exception {
		return version(id) + ", \"versionSituation\": " + ok(get(url(id) + "/situation"), "").lire("$.version");
	}

	/** L'exemple du PO : 200 000 € sur 20 ans, plan validé, fiche ouverte ; cliente née le 01/01/1990. */
	private int planValide(int apport) throws Exception {
		int id = ok(post("/dossiers-credit-immo"), "{\"autreProjet\": true}").lire("$.id");
		ok(put(url(id) + "/projet"),
				"{\"version\": 1, \"bien\": {\"avancement\": \"JE_CHERCHE\", \"natureBien\": \"NEUF\", \"usage\": \"RESIDENCE_PRINCIPALE\"}}");
		ok(put(url(id) + "/cout"), "{\"version\": 2, \"cout\": {\"prix\": 250000, \"fraisAgence\": 5000, \"fraisNotaire\": 18780}}");
		ok(put(url(id) + "/financement"),
				"{\"version\": 3, \"apport\": " + apport + ", \"origines\": [\"EPARGNE\"], \"dureeAns\": 20}");
		ok(put(url(id) + "/situation/revenus"), "{" + versions(id)
				+ ", \"salaires\": [{\"montant\": 4500, \"contrat\": \"CDI\", \"debut\": \"2019-09-02\"}]}");
		ok(put(url(id) + "/situation/charges"), "{" + versions(id) + ", \"aucunCredit\": true}");
		ok(put(url(id) + "/situation/epargne"), "{" + versions(id) + ", \"adultes\": 1, \"enfants\": 0}");
		ok(post(url(id) + "/confirmation"), "{" + versions(id) + ", \"exact\": true}");
		Retour plan = ok(put(url(id) + "/plan"), "{" + version(id) + ", \"dureeAns\": 20, \"decalageMois\": 0, \"jourPrelevement\": 10}");
		ok(post(url(id) + "/plan/validation"), "{\"version\": " + plan.lire("$.dossier.version") + montants(plan, "$.plan.plan") + "}");
		ok(post(url(id) + "/assurance/fiche"), "");
		return id;
	}

	private static String montants(Retour r, String chemin) {
		return ", \"mensualite\": " + r.lire(chemin + ".mensualite") + ", \"coutTotal\": " + r.lire(chemin + ".coutTotal")
				+ ", \"taegPct\": " + r.lire(chemin + ".taegPct");
	}

	private Retour banque(int id, boolean effacer) throws Exception {
		return envoyer(post(url(id) + "/assurance/banque"), "{" + version(id) + ", \"effacerContrat\": " + effacer + "}");
	}

	private Retour contrat(int id) throws Exception {
		int version = ok(get(url(id)), "").lire("$.version");
		return ok(appeler(multipart(url(id) + "/assurance/autre")
				.file(new MockMultipartFile("fichier", "contrat-secret-Dupont.pdf", "application/pdf", FichiersFictifs.pdf()))
				.param("version", String.valueOf(version)).param("nom", "Assur Test").param("coutTotal", "7200")
				.param("coutHuitAns", "2880")));
	}

	private void accepterContrat(Retour r) {
		int numero = r.lire("$.assurance.enCours.numero");
		assurances.etudier(comptes.compteParIdentifiant(CLIENTE), numero, Set.of(), null);
	}

	private Retour confirmer(int id, boolean effacer) throws Exception {
		Retour r = ok(get(url(id) + "/assurance"), "");
		return envoyer(post(url(id) + "/assurance/confirmation"), "{" + version(id) + ", \"numero\": "
				+ r.lire("$.assurance.enCours.numero") + montants(r, "$.assurance.enCours.plan") + ", \"effacerContrat\": " + effacer + "}");
	}

	private int nombre(String table) {
		return sql.queryForObject("select count(*) from credit." + table, Integer.class);
	}

	@Test
	@DisplayName("Banque, puis autre assureur : montants du ticket relus en base, plan toujours validé, contrat chiffré ; journaux muets")
	void parcours(CapturedOutput journaux) throws Exception {
		int id = planValide(73_780);
		Retour r = ok(banque(id, false));
		assertThat(r.<String>lire("$.assurance.enCours.etat")).isEqualTo("ACCEPTEE");
		assertThat(r.nombre("$.assurance.banque.mensuel")).isEqualByComparingTo("50");
		assertThat(r.nombre("$.assurance.banque.huitAns")).isEqualByComparingTo("4800");
		assertThat(r.nombre("$.assurance.banque.total")).isEqualByComparingTo("12000");
		assertThat(r.nombre("$.assurance.banque.tauxAnnuelPct")).isEqualByComparingTo("0.5");
		assertThat(r.<List<String>>lire("$.assurance.garanties[*].code")).hasSize(4);
		ok(confirmer(id, false));

		accepterContrat(contrat(id));
		assertThat(ok(get("/test/emails"), "").corps()).contains("Une réponse est disponible dans votre espace")
				.doesNotContain("accept", "Assur Test");
		r = ok(confirmer(id, false));
		assertThat(r.<Object>lire("$.assurance.enCours")).isNull();
		assertThat(r.nombre("$.dossier.plan.mensualite")).isEqualByComparingTo("1220.99");
		Retour plan = ok(get(url(id) + "/plan"), "");
		assertThat(plan.<List<String>>lire("$.plan.valide.aRevalider")).isEmpty();
		assertThat(plan.nombre("$.plan.valide.contenu.mensualite")).isEqualByComparingTo("1220.99");
		assertThat(plan.nombre("$.plan.plan.taegPct")).isEqualByComparingTo("4.39");
		assertThat(plan.nombre("$.plan.plan.tauxAnnuelAssurancePct")).isEqualByComparingTo("0.3");
		assertThat(ok(get(url(id) + "/situation"), "").nombre("$.calcul.mensualite")).isEqualByComparingTo("1220.99");

		// Contrat téléchargeable, absent de « Mes documents » et des outils, jamais supprimé par cette route.
		String fichier = url(id) + "/documents/fichiers/" + r.lire("$.assurance.confirmee.contrat.id");
		assertThat(appeler(get(fichier)).statut()).isEqualTo(200);
		assertThat(appeler(delete(fichier)).statut()).isEqualTo(404);
		assertThat(ok(get(url(id) + "/documents"), "").corps()).doesNotContain("assurance", "CONTRAT_ASSURANCE");
		assertThat(ok(get("/test/documents-immobilier").param("identifiant", CLIENTE), "").corps()).doesNotContain("assurance");
		assertThat(new String(sql.queryForObject("select contenu from credit.fichier_document", byte[].class),
				StandardCharsets.ISO_8859_1)).doesNotContain("%PDF");

		// Retour à la banque : le contrat est effacé à la confirmation, avec l'accord de la cliente.
		ok(banque(id, false));
		assertThat(confirmer(id, false).<String>lire("$.message")).isEqualTo("Votre contrat déposé sera effacé. Continuer ?");
		assertThat(nombre("fichier_document")).isEqualTo(1);
		ok(confirmer(id, true));
		assertThat(nombre("fichier_document")).isZero();
		assertThat(nombre("assurance_emprunteur")).isEqualTo(1);
		assertThat(sql.queryForList("select acces || ' ' || resultat from credit.acces_document where type_document = 'CONTRAT_ASSURANCE' order by id",
				String.class)).startsWith("DEPOT REUSSI", "TELECHARGEMENT REUSSI").endsWith("SUPPRESSION REUSSI");
		assertThat(Journaux.sansHeure(journaux)).contains("assurance confirmée").doesNotContain("Assur Test", "Dupont", "7200", "1220.99",
				"1990-01-01", "ACCEPTEE", "EN_ETUDE", "acceptée", "refusée par l'assureur");
	}

	@Test
	@DisplayName("Trois clics en même temps : une seule demande part chez l'assureur ; réponse en base sans donnée de santé")
	void doubleClic(CapturedOutput journaux) throws Exception {
		when(assureur.demander(any(), anyLong())).thenReturn(new Reponse(Decision.AVEC_CONDITIONS, new BigDecimal("0.45")));
		int id = planValide(73_779);
		String corps = "{" + version(id) + "}";
		Callable<Integer> clic = () -> envoyer(post(url(id) + "/assurance/banque"), corps).statut();
		try (var ensemble = Executors.newFixedThreadPool(3)) {
			List<Integer> statuts = ensemble.invokeAll(List.of(clic, clic, clic)).stream().map(f -> {
				try {
					return f.get();
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}).sorted().toList();
			assertThat(statuts).containsExactly(200, 412, 412);
		}
		verify(assureur, times(1)).demander(any(), anyLong());
		assertThat(nombre("assurance_emprunteur")).isEqualTo(1);
		assertThat(sql.queryForObject("select tarif_pct from credit.assurance_emprunteur", BigDecimal.class)).isEqualByComparingTo("0.45");
		assertThat(Journaux.sansHeure(journaux)).doesNotContain("AVEC_CONDITIONS", "0.45", "1990-01-01");
	}

	@Test
	@DisplayName("Sans session : 401 ; dossier d'une autre cliente : « introuvable » pour toutes les actions")
	void acces() throws Exception {
		int id = planValide(73_780);
		assertThat(mvc.perform(get(url(id) + "/assurance")).andReturn().getResponse().getStatus()).isEqualTo(401);
		cliente = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-B");
		String assurance = url(id) + "/assurance";
		for (Retour r : List.of(envoyer(get(assurance), ""), envoyer(post(assurance + "/fiche"), ""),
				envoyer(post(assurance + "/banque"), "{\"version\": 1}"), envoyer(post(assurance + "/confirmation"), "{\"version\": 1}"),
				appeler(multipart(assurance + "/autre").param("version", "1")),
				appeler(multipart(assurance + "/autre").file(new MockMultipartFile("fichier", FichiersFictifs.pdf())).param("version", "1")))) {
			assertThat(r.statut()).as(r.corps()).isEqualTo(404);
		}
		assertThat(nombre("assurance_emprunteur")).isZero();
	}

	@Test
	@DisplayName("Fiche du simulateur : ouverte sans session, rien n'est enregistré")
	void fichePublique() throws Exception {
		var r = mvc.perform(get("/fiche-assurance-emprunteur")).andReturn().getResponse();
		assertThat(r.getStatus()).isEqualTo(200);
		String fiche = r.getContentAsString(StandardCharsets.UTF_8);
		assertThat(JsonPath.<String>read(fiche, "$.mention")).isEqualTo("Version provisoire");
		assertThat(fiche).contains("La banque ne demande aucun frais pour étudier un autre contrat.");
		assertThat(nombre("dossier_immobilier")).isZero();
	}

	@Test
	@DisplayName("Dossier supprimé, ou effacé après 6 mois : assurance, réponses, parts et contrat partent avec lui")
	void effacement() throws Exception {
		for (boolean parLaCliente : new boolean[] { true, false }) {
			int id = planValide(73_780);
			Retour r = contrat(id);
			int numero = r.lire("$.assurance.enCours.numero");
			assurances.etudier(comptes.compteParIdentifiant(CLIENTE), numero, Set.of(CalculAssurance.GarantieAssurance.INVALIDITE), "Absente");
			assertThat(nombre("garantie_manquante")).isEqualTo(1);
			if (parLaCliente) {
				ok(appeler(delete(url(id))));
			} else {
				effacement.effacer(LocalDate.of(2027, 6, 25));
			}
			for (String table : List.of("assurance_emprunteur", "garantie_manquante", "part_assuree", "document_immobilier",
					"fichier_document", "plan_financement")) {
				assertThat(nombre(table)).as(table).isZero();
			}
		}
	}

	@Test
	@DisplayName("Compte clôturé : assurance lisible, rien ne change")
	void compteCloture() throws Exception {
		int id = planValide(73_780);
		ok(banque(id, false));
		sql.update("update credit.dossier_immobilier set customer_id = (select customer_id from compte where statut = 'CLOTURE')");
		cliente = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-CLOTURE");
		assertThat(ok(get(url(id) + "/assurance"), "").<String>lire("$.assurance.lecture")).isNotNull();
		assertThat(banque(id, false).statut()).isEqualTo(409);
		assertThat(confirmer(id, false).statut()).isEqualTo(409);
	}

}
