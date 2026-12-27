package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.SessionSansMotDePasse;
import com.example.compteunique.credit.FichiersFictifs;
import com.example.compteunique.messagerie.Canal;
import com.example.compteunique.messagerie.Messagerie;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-707 contre un vrai PostgreSQL (migration V86) : seuils à la signature, demande au conseiller, actions simultanées.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.fonctionnalites.outils-test=true", "app.fonctionnalites.gros-virements=true",
		"app.virements.retards-ms=3600000", "app.documents.cle-test=cle-fictive", "app.documents.antivirus-simule=true",
		"app.documents.limite-virements-mo=1" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class GrosVirementsIT {

	private static final Pattern CODE = Pattern.compile("(\\d{6})");
	private static final String CLIENTE_A = "00000000-0000-4000-8000-00000000000a";
	private static final String TEST = "/test/virements-a-valider";
	private static final long SOLDE = 30_000_000;

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ApplicationContext application;

	@Autowired
	private JdbcTemplate sql;

	@Autowired
	private DemandesVirement demandes;

	@MockitoSpyBean
	private Messagerie messagerie;

	private Cookie cliente;
	private Long beneficiaire;

	@BeforeEach
	void contexte() {
		sql.update("delete from mouvement where virement_id is not null");
		sql.update("delete from virement");
		sql.update("delete from justificatif_virement");
		sql.update("delete from changement_conseiller");
		sql.update("delete from demande_virement");
		sql.update("delete from beneficiaire");
		sql.update("update compte set solde_centimes = ? where customer_id = ?::uuid", SOLDE, CLIENTE_A);
		beneficiaire = sql.queryForObject("""
				insert into beneficiaire (customer_id, iban, nom_verifie, resultat_verification, libelle, ajoute_le, statut)
				values (?::uuid, 'DE89370400440532013000', 'Garage Martin', 'CORRESPOND', 'Garage', now() - interval '3 days', 'ACTIF')
				returning id""", Long.class, CLIENTE_A);
		cliente = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-A");
		clearInvocations(messagerie);
	}

	private MockHttpServletResponse appeler(AbstractMockHttpServletRequestBuilder<?> demande, Cookie session) throws Exception {
		return mvc.perform(demande.cookie(session)).andReturn().getResponse();
	}

	private MockHttpServletResponse json(String url, String corps) throws Exception {
		return appeler(post(url).contentType(MediaType.APPLICATION_JSON).content(corps), cliente);
	}

	private static <T> T lire(MockHttpServletResponse r, String chemin) throws Exception {
		return JsonPath.read(r.getContentAsString(StandardCharsets.UTF_8), chemin);
	}

	private MockHttpServletResponse preparer(String montant) throws Exception {
		return json("/virements", "{\"beneficiaireId\": " + beneficiaire + ", \"montant\": \"" + montant + "\", \"libelle\": \"Voiture\"}");
	}

	private String dernierCode() {
		Matcher code = CODE.matcher(messagerie.dernier(Canal.SMS).orElseThrow().getTexte());
		assertThat(code.find()).isTrue();
		return code.group(1);
	}

	private MockHttpServletResponse signer(int virement, String code) throws Exception {
		return json("/virements/" + virement + "/signature", "{\"code\": \"" + code + "\"}");
	}

	/** Virement ordinaire préparé et signé. */
	private void executer(String montant) throws Exception {
		int id = lire(preparer(montant), "$.virementId");
		assertThat(signer(id, dernierCode()).getStatus()).isEqualTo(200);
	}

	private MockHttpServletResponse demander(String cle, String montant) throws Exception {
		return appeler(multipart("/virements/demandes")
				.file(new MockMultipartFile("fichier", "facture-secrete.pdf", "application/pdf", FichiersFictifs.pdf()))
				.param("cle", cle).param("beneficiaireId", beneficiaire.toString()).param("montant", montant)
				.param("libelle", "Voiture").param("motif", "Motif tres prive"), cliente);
	}

	private int demande(String montant) throws Exception {
		MockHttpServletResponse r = demander(UUID.randomUUID().toString(), montant);
		assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(201);
		return lire(r, "$.id");
	}

	private MockHttpServletResponse decider(int id, boolean accord) throws Exception {
		return json(TEST + "/" + id + "/decision", "{\"accord\": " + accord + ", \"motif\": \"Facture vue\"}");
	}

	private int autorisee(String montant) throws Exception {
		int id = demande(montant);
		assertThat(json(TEST + "/" + id + "/justificatif", "").getStatus()).isEqualTo(200);
		assertThat(decider(id, true).getStatus()).isEqualTo(200);
		return id;
	}

	private MockHttpServletResponse annuler(int id, String statut) throws Exception {
		return json("/virements/demandes/" + id + "/annulation", "{\"statut\": \"" + statut + "\"}");
	}

	private long solde() {
		return sql.queryForObject("select solde_centimes from compte where customer_id = ?::uuid", Long.class, CLIENTE_A);
	}

	private String statut(int id) {
		return sql.queryForObject("select statut from demande_virement where id = ?", String.class, id);
	}

	private int nombre(String table) {
		return sql.queryForObject("select count(*) from " + table, Integer.class);
	}

	private static List<Integer> ensemble(Callable<MockHttpServletResponse> un, Callable<MockHttpServletResponse> deux)
			throws Exception {
		List<Integer> statuts = new ArrayList<>();
		try (ExecutorService taches = Executors.newFixedThreadPool(2)) {
			for (Future<MockHttpServletResponse> f : taches.invokeAll(List.of(un, deux))) {
				statuts.add(f.get().getStatus());
			}
		}
		return statuts.stream().sorted().toList();
	}

	@Test
	@DisplayName("Deux virements de 9 000 € préparés puis signés en même temps : un seul débit, l'autre demande l'accord du conseiller")
	void deuxSignaturesSimultanees() throws Exception {
		int un = lire(preparer("9000"), "$.virementId");
		String codeUn = dernierCode();
		int deux = lire(preparer("9000"), "$.virementId");
		String codeDeux = dernierCode();

		assertThat(ensemble(() -> signer(un, codeUn), () -> signer(deux, codeDeux))).containsExactly(200, 409);
		assertThat(solde()).isEqualTo(SOLDE - 900_000);
		MockHttpServletResponse troisieme = preparer("1000");
		assertThat(troisieme.getStatus()).isEqualTo(422);
		assertThat(GrosVirementsIT.<String>lire(troisieme, "$.seuil")).isEqualTo("JOUR");
	}

	@Test
	@DisplayName("Parcours complet : seuil, demande sans SMS, justificatif ouvert, accord, code, un seul débit, puis 100 € acceptés")
	void parcours(CapturedOutput journaux) throws Exception {
		assertThat(preparer("9999,99").getStatus()).isEqualTo(202);
		clearInvocations(messagerie);
		MockHttpServletResponse bloque = preparer("22900");
		assertThat(bloque.getStatus()).isEqualTo(422);
		assertThat(GrosVirementsIT.<Boolean>lire(bloque, "$.depotPossible")).isTrue();
		assertThat(appeler(multipart("/virements/demandes").param("cle", UUID.randomUUID().toString())
				.param("beneficiaireId", beneficiaire.toString()).param("montant", "22900").param("motif", "Achat"), cliente)
				.getStatus()).as("sans justificatif").isEqualTo(400);
		assertThat(nombre("demande_virement")).isZero();

		int id = demande("22900");
		assertThat(statut(id)).isEqualTo("BLOQUE");
		verify(messagerie, never()).envoyerSms(any(), any());
		String brut = new String(sql.queryForObject("select nom || contenu from justificatif_virement", byte[].class),
				StandardCharsets.ISO_8859_1);
		assertThat(brut).doesNotContain("facture", "%PDF");
		assertThat(json("/virements/demandes/" + id + "/code", "").getStatus()).as("pas encore autorisé").isEqualTo(409);
		assertThat(decider(id, true).getStatus()).as("justificatif pas ouvert").isEqualTo(409);

		MockHttpServletResponse attente = appeler(get(TEST), cliente);
		Map<String, Object> ligne = GrosVirementsIT.<List<Map<String, Object>>>lire(attente, "$.enAttente").get(0);
		assertThat(ligne).containsEntry("ibanMasque", "•••• 3000").containsEntry("seuil", "JOUR")
				.containsEntry("totalCentimes", 2_290_000).containsEntry("conseiller", "Conseiller fictif 1");
		assertThat((String) ligne.get("cliente")).doesNotContain("TEST-CLIENTE-A");
		MockHttpServletResponse fichier = json(TEST + "/" + id + "/justificatif", "");
		assertThat(fichier.getContentAsByteArray()).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
		assertThat(decider(id, true).getStatus()).isEqualTo(200);
		assertThat(messagerie.dernier(Canal.EMAIL).orElseThrow().getTexte()).contains("autorisé").doesNotContainPattern("\\d");
		assertThat(sql.queryForObject("select count(*) from recette.modification where page = ?", Integer.class, TEST))
				.isPositive();
		assertThat(solde()).isEqualTo(SOLDE);

		MockHttpServletResponse recap = json("/virements/demandes/" + id + "/code", "");
		assertThat(recap.getStatus()).isEqualTo(202);
		int virement = lire(recap, "$.virementId");
		String code = dernierCode();
		assertThat(ensemble(() -> signer(virement, code), () -> signer(virement, code))).containsExactly(200, 410);
		assertThat(solde()).isEqualTo(SOLDE - 2_290_000);
		assertThat(statut(id)).isEqualTo("EXECUTE");
		assertThat(json("/virements/demandes/" + id + "/code", "").getStatus()).isEqualTo(409);
		assertThat(appeler(get("/virements/demandes"), cliente).getContentAsString(StandardCharsets.UTF_8))
				.contains("EXECUTE").doesNotContain("Facture vue");
		executer("100");

		// Refusé ensuite par la banque du bénéficiaire : recrédité, mais l'autorisation ne sert plus.
		assertThat(json("/test/virements/" + virement + "/refus", "{}").getStatus()).isEqualTo(200);
		assertThat(solde()).isEqualTo(SOLDE - 10_000);
		assertThat(json("/virements/demandes/" + id + "/code", "").getStatus()).isEqualTo(409);

		List<String> lignes = journaux.getAll().lines().filter(l -> l.contains("conseiller")).toList();
		assertThat(lignes).anyMatch(l -> l.contains("virement bloqué en attente du conseiller"))
				.anyMatch(l -> l.contains("virement autorisé par le conseiller"))
				.allSatisfy(l -> assertThat(l).doesNotContain("\"montant\""));
		assertThat(journaux.getAll()).doesNotContain("DE8937", "Garage Martin", "Motif tres prive", "facture-secrete", "Facture vue");
		// PO 09/12/2026 : « virement émis » garde son montant, même pour un virement autorisé.
		assertThat(journaux.getAll().lines().filter(l -> l.contains("virement émis"))).anyMatch(l -> l.contains("22900.00"));
	}

	@Test
	@DisplayName("Signature traitée mais réponse perdue, puis renvoyée : un seul débit et un seul mouvement")
	void reponsePerdue() throws Exception {
		int id = lire(preparer("9000"), "$.virementId");
		String code = dernierCode();
		signer(id, code);
		assertThat(signer(id, code).getStatus()).isEqualTo(410);
		assertThat(solde()).isEqualTo(SOLDE - 900_000);
		assertThat(sql.queryForObject("select count(*) from mouvement where virement_id = ?", Integer.class, id)).isEqualTo(1);
	}

	@Test
	@DisplayName("Double clic : deux envois simultanés de la même demande n'en créent qu'une")
	void doubleEnvoi() throws Exception {
		String cle = UUID.randomUUID().toString();
		assertThat(ensemble(() -> demander(cle, "22900"), () -> demander(cle, "22900"))).containsExactly(201, 201);
		assertThat(nombre("demande_virement")).isEqualTo(1);
		assertThat(nombre("justificatif_virement")).isEqualTo(1);
		assertThat(demander(cle, "22900").getStatus()).isEqualTo(201);
		assertThat(nombre("demande_virement")).isEqualTo(1);
	}

	@Test
	@DisplayName("La cliente annule pendant que le conseiller décide : une seule action gagne, l'autre est refusée")
	void annulationPendantDecision() throws Exception {
		for (int i = 0; i < 5; i++) {
			int id = demande("22900");
			json(TEST + "/" + id + "/justificatif", "");
			assertThat(ensemble(() -> annuler(id, "BLOQUE"), () -> decider(id, true))).containsExactly(200, 409);
			assertThat(statut(id)).isIn("ANNULE", "AUTORISE");
			assertThat(sql.queryForObject("select count(*) from justificatif_virement where demande_id = ?", Integer.class, id))
					.isEqualTo("ANNULE".equals(statut(id)) ? 0 : 1);
		}
	}

	@Test
	@DisplayName("Annulation d'une demande autorisée dont le code est déjà envoyé : le code ne sert plus, rien n'est débité")
	void annulationApresCode() throws Exception {
		int id = autorisee("22900");
		int virement = lire(json("/virements/demandes/" + id + "/code", ""), "$.virementId");
		String code = dernierCode();
		assertThat(ensemble(() -> annuler(id, "AUTORISE"), () -> signer(virement, code)).get(0)).isEqualTo(200);
		assertThat(solde()).isEqualTo("ANNULE".equals(statut(id)) ? SOLDE : SOLDE - 2_290_000);
	}

	@Test
	@DisplayName("Retard traité par deux serveurs en même temps : un seul changement de conseiller et un seul e-mail")
	void retardDeuxServeurs() throws Exception {
		int id = demande("22900");
		int annulee = demande("30000");
		annuler(annulee, "BLOQUE");
		sql.update("update demande_virement set echeance = now() - interval '1 minute'");
		clearInvocations(messagerie);

		try (ExecutorService serveurs = Executors.newFixedThreadPool(2)) {
			for (Future<Object> f : serveurs.invokeAll(List.of(this::retards, this::retards))) {
				f.get();
			}
		}
		assertThat(nombre("changement_conseiller")).isEqualTo(1);
		verify(messagerie, times(1)).envoyerEmail(any(), contains("plus de temps"), any());
		assertThat(statut(id)).isEqualTo("BLOQUE");
		assertThat(sql.queryForObject("select conseiller from demande_virement where id = ?", String.class, id))
				.isEqualTo("Conseiller fictif 2");
		assertThat(json(TEST + "/" + id + "/retard", "").getStatus()).isEqualTo(200);
		assertThat(json(TEST + "/" + annulee + "/retard", "").getStatus()).isEqualTo(409);
	}

	private Object retards() {
		demandes.traiterRetards();
		return null;
	}

	@Test
	@DisplayName("Trois codes faux : l'accord reste, nouveau code après 30 minutes ; bénéficiaire supprimé ou solde insuffisant : rien ne part")
	void codesFauxEtNouveauxControles() throws Exception {
		int id = autorisee("22900");
		int virement = lire(json("/virements/demandes/" + id + "/code", ""), "$.virementId");
		for (int essai = 0; essai < 3; essai++) {
			assertThat(signer(virement, "abc").getStatus()).isEqualTo(400);
		}
		assertThat(statut(id)).isEqualTo("AUTORISE");
		assertThat(json("/virements/demandes/" + id + "/code", "").getStatus()).isEqualTo(409);
		sql.update("update demande_virement set codes_bloques_jusqu_au = now()");

		sql.update("update compte set solde_centimes = 100 where customer_id = ?::uuid", CLIENTE_A);
		assertThat(GrosVirementsIT.<String>lire(json("/virements/demandes/" + id + "/code", ""), "$.message"))
				.isEqualTo("Solde insuffisant");
		sql.update("update compte set solde_centimes = ? where customer_id = ?::uuid", SOLDE, CLIENTE_A);

		int nouveau = lire(json("/virements/demandes/" + id + "/code", ""), "$.virementId");
		String code = dernierCode();
		sql.update("update beneficiaire set statut = 'SUPPRIME' where id = ?", beneficiaire);
		assertThat(signer(nouveau, code).getStatus()).isEqualTo(404);
		assertThat(sql.queryForObject("select statut from virement where id = ?", String.class, nouveau)).isEqualTo("ANNULE");
		assertThat(solde()).isEqualTo(SOLDE);
	}

	@Test
	@DisplayName("Demande d'une autre cliente : invisible, ni annulée, ni signée, ni lue ; trace au journal de sécurité")
	void autreCliente() throws Exception {
		int id = autorisee("22900");
		Cookie autre = SessionSansMotDePasse.ouvrir(application, "TEST-CLIENTE-B");
		assertThat(appeler(get("/virements/demandes"), autre).getContentAsString()).isEqualTo("[]");
		cliente = autre;
		assertThat(annuler(id, "AUTORISE").getStatus()).isEqualTo(404);
		assertThat(json("/virements/demandes/" + id + "/code", "").getStatus()).isEqualTo(404);
		assertThat(appeler(get("/virements/demandes/" + id + "/justificatif"), autre).getStatus()).isEqualTo(404);
		assertThat(sql.queryForObject("select count(*) from journal_securite where evenement = 'ACCES_DOCUMENT_REFUSE'",
				Integer.class)).isGreaterThanOrEqualTo(3);
		assertThat(statut(id)).isEqualTo("AUTORISE");
		assertThat(mvc.perform(get("/virements/demandes")).andReturn().getResponse().getStatus()).isEqualTo(401);
	}

	@Test
	@DisplayName("Virements passés fictifs : comptés dans les seuils, sans toucher au solde ; « Effacer » garde les vrais")
	void fictifs() throws Exception {
		executer("100");
		long avant = solde();
		int mouvements = nombre("mouvement");
		MockHttpServletResponse ajoute = json(TEST + "/fictifs",
				"{\"identifiant\": \"TEST-CLIENTE-A\", \"le\": \"" + java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Paris")).withSecond(0).withNano(0)
						+ "\", \"montant\": \"9900\"}");
		assertThat(ajoute.getStatus()).isEqualTo(200);
		assertThat(GrosVirementsIT.<Integer>lire(ajoute, "$.jourCentimes")).isEqualTo(1_000_000);
		assertThat(preparer("1").getStatus()).isEqualTo(422);
		assertThat(solde()).isEqualTo(avant);
		assertThat(nombre("mouvement")).isEqualTo(mouvements);
		assertThat(json(TEST + "/fictifs", "{\"identifiant\": \"TEST-CLIENTE-A\", \"le\": \"2099-01-01T10:00\", \"montant\": \"1\"}")
				.getStatus()).isEqualTo(400);
		assertThat(json(TEST + "/fictifs", "{\"identifiant\": \"TEST-CLIENTE-B\", \"le\": \"2026-01-01T10:00\", \"montant\": \"1\"}")
				.getStatus()).as("sans bénéficiaire").isEqualTo(409);

		assertThat(GrosVirementsIT.<Integer>lire(appeler(delete(TEST + "/fictifs").param("identifiant", "TEST-CLIENTE-A"), cliente),
				"$.fictifs")).isZero();
		assertThat(nombre("virement")).isEqualTo(1);
		assertThat(preparer("1").getStatus()).isEqualTo(202);
	}

	@Test
	@DisplayName("Base : une autorisation ne peut pas être exécutée deux fois")
	void uneSeuleExecutionEnBase() throws Exception {
		int id = autorisee("22900");
		String ajout = """
				insert into virement (compte_id, beneficiaire_id, nom_beneficiaire, iban_beneficiaire, montant_centimes, libelle,
				 statut, cree_le, execute_le, code_hache, code_envoye_le, demande_id)
				select compte_id, beneficiaire_id, 'x', 'x', 1, 'x', ?, now(), now(), 'x', now(), id from demande_virement where id = ?""";
		sql.update(ajout, "REFUSE", id);
		assertThatThrownBy(() -> sql.update(ajout, "EXECUTE", id)).isInstanceOf(DataIntegrityViolationException.class);
	}

}
