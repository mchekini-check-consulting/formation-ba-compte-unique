package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.SessionSansMotDePasse;
import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-604 contre un vrai PostgreSQL (migration V79) : dépôt, chiffrement, accès, remplacement, limites et effacement.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.test.date-metier-modifiable=true", "app.fonctionnalites.outils-test=true",
		"app.fonctionnalites.demande-credit-immo=true", "app.credit.effacement-dossiers-ms=3600000",
		"app.documents.cle-test=cle-fictive", "app.documents.antivirus-simule=true", "app.documents.limite-totale-mo=1" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class DocumentImmobilierIT {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);
	private static final String IMPOTS = "IMPOTS-0";
	private static final String NOM = "avis-secret-Dupont.pdf";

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
	private Antivirus antivirus;

	@MockitoSpyBean
	private Fonctionnalites fonctionnalites;

	private Cookie cliente;

	@BeforeEach
	void contexte() {
		sql.update("delete from credit.dossier_immobilier");
		sql.update("delete from credit.situation_declaree");
		sql.update("delete from credit.acces_document");
		sql.update("delete from alertes.journal where origine = 'Documents du prêt immobilier'");
		sql.update("update compte set statut = 'ACTIF' where customer_id = '00000000-0000-4000-8000-00000000000a'");
		sql.update("update dossier set date_expiration_piece = date '2035-01-01'");
		dateMetier.changer(JOUR.atTime(10, 0), "Test CU-604");
		connecter("TEST-CLIENTE-A");
	}

	private void connecter(String identifiant) {
		cliente = SessionSansMotDePasse.ouvrir(application, identifiant);
	}

	private MockHttpServletResponse appeler(AbstractMockHttpServletRequestBuilder<?> demande) throws Exception {
		return mvc.perform(demande.cookie(cliente)).andReturn().getResponse();
	}

	private static <T> T lire(MockHttpServletResponse r, String chemin) throws Exception {
		return JsonPath.read(r.getContentAsString(StandardCharsets.UTF_8), chemin);
	}

	private MockHttpServletResponse envoyer(MockHttpServletRequestBuilder demande,
			String json) throws Exception {
		MockHttpServletResponse r = appeler(demande.contentType(MediaType.APPLICATION_JSON).content(json));
		assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isLessThan(300);
		return r;
	}

	private static String url(int id) {
		return "/dossiers-credit-immo/" + id;
	}

	private String versions(int id) throws Exception {
		return "\"version\": " + lire(appeler(get(url(id))), "$.version") + ", \"versionSituation\": "
				+ lire(appeler(get(url(id) + "/situation")), "$.version");
	}

	private void charges(int id, String credits) throws Exception {
		envoyer(put(url(id) + "/situation/charges"), "{" + versions(id) + ", \"credits\": [" + credits + "], \"aucunCredit\": "
				+ credits.isEmpty() + "}");
	}

	private void confirmer(int id) throws Exception {
		envoyer(post(url(id) + "/confirmation"), "{" + versions(id) + ", \"exact\": true}");
	}

	/** Dossier confirmé d'une salariée : bien ancien, promesse signée, un crédit auto. */
	private int dossier() throws Exception {
		int id = lire(envoyer(post("/dossiers-credit-immo"), "{\"autreProjet\": true}"), "$.id");
		envoyer(put(url(id) + "/projet"), """
				{"version": 1, "bien": {"avancement": "SIGNE", "natureBien": "ANCIEN", "usage": "RESIDENCE_PRINCIPALE",
				 "departement": "33", "commune": "Bordeaux", "surface": 70, "dateLimite": "2027-02-15"}}""");
		envoyer(put(url(id) + "/cout"), "{\"version\": 2, \"cout\": {\"prix\": 250000, \"travaux\": 20000, \"fraisNotaire\": 20120}}");
		envoyer(put(url(id) + "/financement"), "{\"version\": 3, \"apport\": 90120, \"origines\": [\"EPARGNE\"], \"dureeAns\": 20}");
		envoyer(put(url(id) + "/situation/revenus"), "{" + versions(id)
				+ ", \"salaires\": [{\"montant\": 4500, \"contrat\": \"CDI\", \"debut\": \"2019-09-02\"}]}");
		charges(id, """
				{"type": "AUTO", "mensualite": 200, "capitalRestant": 5000, "dateFin": "2028-06-30", "solde": false}""");
		envoyer(put(url(id) + "/situation/epargne"), "{" + versions(id) + ", \"adultes\": 1, \"enfants\": 0}");
		confirmer(id);
		return id;
	}

	private MockHttpServletResponse deposer(int id, String document, byte[] contenu) throws Exception {
		return appeler(multipart(url(id) + "/documents").file(new MockMultipartFile("fichier", NOM, "text/html", contenu))
				.param("document", document));
	}

	private MockHttpServletResponse documents(int id) throws Exception {
		return appeler(get(url(id) + "/documents"));
	}

	private static Map<String, Object> document(MockHttpServletResponse r, String cle) throws Exception {
		return DocumentImmobilierIT.<List<Map<String, Object>>>lire(r, "$.documents[?(@.cle == '" + cle + "')]").get(0);
	}

	private int fichier(int id) throws Exception {
		return lire(documents(id), "$.documents[?(@.fichiers.length() > 0)].fichiers[0].id") instanceof List<?> l ? (int) l.get(0) : 0;
	}

	private int nombre(String table) {
		return sql.queryForObject("select count(*) from credit." + table, Integer.class);
	}

	private List<String> traces() {
		return sql.queryForList("select acces || ' ' || resultat || ' ' || coalesce(type_document, '-') from credit.acces_document order by id",
				String.class);
	}

	@Test
	@DisplayName("Dépôt après confirmation : confirmé, repoussé de 6 mois, chiffré en base ; téléchargement protégé ; rien dans les journaux")
	void parcours(CapturedOutput journaux) throws Exception {
		assertThat(mvc.perform(get(url(1) + "/documents")).andReturn().getResponse().getStatus()).isEqualTo(401);
		int id = dossier();
		assertThat(DocumentImmobilierIT.<List<String>>lire(documents(id), "$.documents[*].titre")).containsExactly(
				"Bulletins de salaire : salaire 1 (CDI)", "Avis d'imposition", "Relevés de vos autres banques",
				"Tableau de remboursement : crédit auto", "Promesse de vente", "Devis des travaux", "Diagnostic énergétique");

		dateMetier.changer(JOUR.plusDays(20).atTime(10, 0), "Test CU-604");
		connecter("TEST-CLIENTE-A");
		byte[] pdf = FichiersFictifs.pdf();
		MockHttpServletResponse depose = deposer(id, IMPOTS, pdf);
		assertThat(depose.getStatus()).isEqualTo(200);
		assertThat(document(depose, IMPOTS)).containsEntry("etat", "RECU").containsEntry("depot", true);
		assertThat(DocumentImmobilierIT.<Integer>lire(depose, "$.recus")).isEqualTo(1);
		MockHttpServletResponse dossier = appeler(get(url(id)));
		assertThat(DocumentImmobilierIT.<String>lire(dossier, "$.confirmeLe")).startsWith("2026-12-24");
		assertThat(DocumentImmobilierIT.<String>lire(dossier, "$.effaceLe")).isEqualTo("2027-07-13");

		Map<String, Object> ligne = sql.queryForMap("select nom, contenu, version_cle, format, taille from credit.fichier_document");
		String brut = new String((byte[]) ligne.get("nom"), StandardCharsets.ISO_8859_1)
				+ new String((byte[]) ligne.get("contenu"), StandardCharsets.ISO_8859_1);
		assertThat(brut).doesNotContain("Dupont", "avis", "%PDF", "%%EOF", "Catalog");
		assertThat(ligne).containsEntry("version_cle", 0).containsEntry("format", "PDF").containsEntry("taille", pdf.length);

		MockHttpServletResponse recu = appeler(get(url(id) + "/documents/fichiers/" + fichier(id)));
		assertThat(recu.getContentAsByteArray()).isEqualTo(pdf);
		assertThat(recu.getContentType()).isEqualTo("application/pdf");
		assertThat(recu.getHeader(HttpHeaders.CONTENT_DISPOSITION)).startsWith("attachment");
		assertThat(recu.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
		assertThat(recu.getHeader("Content-Security-Policy")).contains("sandbox");
		assertThat(recu.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
		assertThat(traces()).containsExactly("DEPOT REUSSI IMPOTS", "TELECHARGEMENT REUSSI IMPOTS");
		assertThat(journaux.getAll()).doesNotContain("Dupont", "secret", "%PDF");
	}

	@Test
	@DisplayName("Virus puis nouveau dépôt ; antivirus indisponible ; faux PDF : un refus n'enregistre que sa trace")
	void refus() throws Exception {
		int id = dossier();
		doReturn(Resultat.VIRUS_TROUVE, Resultat.INDISPONIBLE, Resultat.AUCUN_VIRUS).when(antivirus).controler(any(), any());
		assertThat(DocumentImmobilierIT.<String>lire(deposer(id, IMPOTS, FichiersFictifs.pdf()), "$.message")).contains("virus");
		MockHttpServletResponse panne = deposer(id, IMPOTS, FichiersFictifs.pdf());
		assertThat(panne.getStatus()).isEqualTo(503);
		assertThat(DocumentImmobilierIT.<String>lire(panne, "$.message")).contains("Réessayez dans quelques minutes");
		assertThat(deposer(id, IMPOTS, "du texte".getBytes(StandardCharsets.UTF_8)).getStatus()).isEqualTo(400);
		assertThat(appeler(multipart(url(id) + "/documents").param("document", IMPOTS)).getStatus()).isEqualTo(400);
		assertThat(nombre("document_immobilier")).isZero();
		assertThat(nombre("fichier_document")).isZero();
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(200);
		assertThat(traces()).containsExactly("DEPOT VIRUS IMPOTS", "DEPOT ANTIVIRUS_INDISPONIBLE IMPOTS", "DEPOT FORMAT IMPOTS",
				"DEPOT UN_SEUL_FICHIER IMPOTS", "DEPOT REUSSI IMPOTS");
	}

	@Test
	@DisplayName("Dossier et document d'une autre cliente : introuvables, tentatives tracées et gardées dans le journal de sécurité")
	void autreCliente() throws Exception {
		int id = dossier();
		deposer(id, IMPOTS, FichiersFictifs.pdf());
		int fichier = fichier(id);
		sql.update("delete from credit.acces_document");
		connecter("TEST-CLIENTE-B");
		int leSien = lire(envoyer(post("/dossiers-credit-immo"), "{}"), "$.id");
		for (AbstractMockHttpServletRequestBuilder<?> essai : List.of(get(url(id) + "/documents"),
				get(url(id) + "/documents/fichiers/" + fichier), delete(url(id) + "/documents/fichiers/" + fichier),
				get(url(leSien) + "/documents/fichiers/" + fichier), delete(url(leSien) + "/documents/fichiers/" + fichier))) {
			MockHttpServletResponse r = appeler(essai);
			assertThat(r.getStatus()).isEqualTo(404);
			assertThat(DocumentImmobilierIT.<String>lire(r, "$.message")).isEqualTo("Document introuvable");
		}
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(404);
		assertThat(traces()).containsExactly("CONSULTATION INTROUVABLE -", "TELECHARGEMENT INTROUVABLE -",
				"SUPPRESSION INTROUVABLE -", "TELECHARGEMENT INTROUVABLE IMPOTS", "SUPPRESSION INTROUVABLE IMPOTS",
				"DEPOT INTROUVABLE -");
		assertThat(sql.queryForObject("select count(*) from journal_securite where evenement = 'ACCES_DOCUMENT_REFUSE' "
				+ "and customer_id = '00000000-0000-4000-8000-00000000000b'", Integer.class))
				.isEqualTo(6);
		assertThat(nombre("fichier_document")).isEqualTo(1);
	}

	@Test
	@DisplayName("Crédit retiré : « n'est plus demandé », à confirmer avant tout nouveau dépôt ; aucun compte ailleurs ; pièce expirée")
	void recalcul() throws Exception {
		int id = dossier();
		String credit = "CREDIT-" + sql.queryForObject("select max(id) from credit.credit_declare", Long.class);
		deposer(id, credit, FichiersFictifs.pdf());
		charges(id, "");
		MockHttpServletResponse r = documents(id);
		assertThat(document(r, credit)).containsEntry("etat", "PLUS_DEMANDE").containsEntry("suppression", true);
		assertThat(DocumentImmobilierIT.<String>lire(r, "$.messageDepot")).contains("Confirmez vos informations");
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(409);
		confirmer(id);
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(200);

		r = envoyer(put(url(id) + "/documents/autres-banques"), "{\"aucun\": true}");
		assertThat(DocumentImmobilierIT.<List<String>>lire(r, "$.documents[*].cle")).doesNotContain("RELEVES_BANCAIRES-0")
				.doesNotContain("PIECE_IDENTITE-0");
		sql.update("update dossier set date_expiration_piece = date '2026-12-23'");
		assertThat(document(documents(id), "PIECE_IDENTITE-0")).containsEntry("etat", "A_DEPOSER");
	}

	@Test
	@DisplayName("À remplacer : l'ancien fichier reste si le nouveau est refusé, puis disparaît de la base")
	void remplacement() throws Exception {
		int id = dossier();
		deposer(id, IMPOTS, FichiersFictifs.pdf());
		int ancien = fichier(id);
		sql.update("update credit.document_immobilier set etat = 'A_REMPLACER', raison = 'ILLISIBLE'");
		assertThat(deposer(id, IMPOTS, "du texte".getBytes(StandardCharsets.UTF_8)).getStatus()).isEqualTo(400);
		assertThat(document(documents(id), IMPOTS)).containsEntry("etat", "A_REMPLACER")
				.containsEntry("raison", "Le document est illisible.");
		assertThat(fichier(id)).isEqualTo(ancien);
		assertThat(document(deposer(id, IMPOTS, FichiersFictifs.pdf()), IMPOTS)).containsEntry("etat", "RECU").containsEntry("raison", null);
		assertThat(sql.queryForObject("select count(*) from credit.fichier_document where id = ?", Integer.class, ancien)).isZero();
		assertThat(nombre("fichier_document")).isEqualTo(1);
		assertThat(traces()).endsWith("REMPLACEMENT FORMAT IMPOTS", "REMPLACEMENT REUSSI IMPOTS");
	}

	@Test
	@DisplayName("CU-619 : virus choisi une fois, puis dépôt accepté ; « à remplacer » vu par la cliente, e-mail sans détail, journal")
	void outilsDeTest() throws Exception {
		int id = dossier();
		String cliente = "\"identifiant\": \"TEST-CLIENTE-A\"";
		envoyer(put("/test/antivirus"), "{" + cliente + ", \"resultat\": \"VIRUS_TROUVE\"}");
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(400);
		assertThat(DocumentImmobilierIT.<String>lire(appeler(get("/test/antivirus").param("identifiant", "TEST-CLIENTE-A")), "$.resultat"))
				.isEqualTo("AUCUN_VIRUS");
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(200);

		MockHttpServletResponse liste = appeler(get("/test/documents-immobilier").param("identifiant", "TEST-CLIENTE-A"));
		assertThat(liste.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("Dupont").contains("Avis d'imposition");
		String decision = "/test/documents-immobilier/" + lire(liste, "$[0].documents[0].id") + "/decision";
		assertThat(appeler(post(decision).contentType(MediaType.APPLICATION_JSON).content("{" + cliente + ", \"accepte\": false}"))
				.getStatus()).isEqualTo(400);
		envoyer(post(decision), "{" + cliente + ", \"accepte\": false, \"raison\": \"INCOMPLET\"}");
		assertThat(document(documents(id), IMPOTS)).containsEntry("etat", "A_REMPLACER").containsEntry("raison", "Le document est incomplet.");
		assertThat(appeler(get("/test/emails")).getContentAsString(StandardCharsets.UTF_8))
				.contains("Un document est à remplacer dans votre espace").doesNotContain("incomplet", "imposition");
		deposer(id, IMPOTS, FichiersFictifs.pdf());
		envoyer(post(decision), "{" + cliente + ", \"accepte\": true}");
		assertThat(appeler(delete(url(id) + "/documents/fichiers/" + fichier(id))).getStatus()).isEqualTo(409);
		assertThat(sql.queryForList("select objet from recette.modification order by id desc limit 4", String.class))
				.allSatisfy(o -> assertThat(o).contains("simulé", "dossier " + id).doesNotContain("TEST-CLIENTE-A"));
	}

	@Test
	@DisplayName("Limite totale (1 Mo ici) : rien n'est enregistré, une seule alerte par jour")
	void limiteTotale() throws Exception {
		int id = dossier();
		deposer(id, IMPOTS, FichiersFictifs.pdf());
		byte[] gros = FichiersFictifs.pdfDe(1024 * 1024);
		for (int jour = 0; jour < 2; jour++) {
			dateMetier.changer(JOUR.plusDays(jour).atTime(10, 0), "Test CU-604");
			connecter("TEST-CLIENTE-A");
			for (int essai = 0; essai < 2; essai++) {
				MockHttpServletResponse r = deposer(id, "DEVIS-0", gros);
				assertThat(r.getStatus()).isEqualTo(503);
				assertThat(DocumentImmobilierIT.<String>lire(r, "$.message"))
						.isEqualTo("Le dépôt est indisponible pour le moment. Réessayez plus tard.");
			}
		}
		assertThat(nombre("document_immobilier")).isEqualTo(1);
		assertThat(sql.queryForObject("select count(*) from alertes.journal where origine = 'Documents du prêt immobilier'",
				Integer.class)).isEqualTo(2);
	}

	@Test
	@DisplayName("Compte clôturé : télécharger et supprimer seulement ; interrupteur désactivé : aucun accès")
	void compteCloture() throws Exception {
		int id = dossier();
		deposer(id, IMPOTS, FichiersFictifs.pdf());
		int fichier = fichier(id);
		sql.update("update compte set statut = 'CLOTURE' where customer_id = '00000000-0000-4000-8000-00000000000a'");
		assertThat(deposer(id, "DEVIS-0", FichiersFictifs.pdf()).getStatus()).isEqualTo(409);
		assertThat(appeler(get(url(id) + "/documents/fichiers/" + fichier)).getStatus()).isEqualTo(200);
		assertThat(appeler(delete(url(id) + "/documents/fichiers/" + fichier)).getStatus()).isEqualTo(200);
		assertThat(nombre("document_immobilier")).isZero();
		doReturn(Map.of()).when(fonctionnalites).etats();
		assertThat(documents(id).getStatus()).isEqualTo(409);
		assertThat(deposer(id, IMPOTS, FichiersFictifs.pdf()).getStatus()).isEqualTo(409);
	}

	@Test
	@DisplayName("Dossier supprimé, ou effacé après 6 mois : documents et contenus effacés, traces gardées sans donnée personnelle")
	void effacement() throws Exception {
		for (boolean parLaCliente : new boolean[] { true, false }) {
			int id = dossier();
			deposer(id, IMPOTS, FichiersFictifs.pdf());
			if (parLaCliente) {
				appeler(delete(url(id)));
			} else {
				effacement.effacer(LocalDate.of(2027, 6, 23));
				assertThat(nombre("fichier_document")).isEqualTo(1);
				effacement.effacer(LocalDate.of(2027, 6, 24));
			}
			assertThat(nombre("document_immobilier")).isZero();
			assertThat(nombre("fichier_document")).isZero();
		}
		assertThat(traces()).containsExactly("DEPOT REUSSI IMPOTS", "SUPPRESSION REUSSI IMPOTS", "DEPOT REUSSI IMPOTS",
				"EFFACEMENT REUSSI IMPOTS");
	}

}
