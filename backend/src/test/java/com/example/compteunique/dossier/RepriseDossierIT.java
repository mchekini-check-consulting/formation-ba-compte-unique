package com.example.compteunique.dossier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// CU-573 (recette du 23/12/2026) : la reprise d'un dossier existant ne change rien au dossier tant que la pièce ET le
// selfie ne sont pas validés par le partenaire, interrogé par le serveur. Routes et base réelles, partenaire simulé.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RepriseDossierIT {

	private static final String MOBILE_CLIENTE = "0600000001";
	private static final String MOBILE_AUTRE = "0600000666";
	private static final String REUSSI = "\"suite\":\"POURSUIVRE\"";
	private static final String REFUSE = "\"suite\":\"ANNULER\"";

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	/** Réponses du partenaire, par adresse ; null : erreur 500. */
	private static volatile Map<String, String> partenaire = Map.of();
	private static final HttpServer SERVEUR = demarrer();

	@Autowired
	private MockMvc http;

	@Autowired
	private JdbcTemplate base;

	@DynamicPropertySource
	static void adresses(DynamicPropertyRegistry registre) {
		String url = "http://localhost:" + SERVEUR.getAddress().getPort();
		registre.add("app.conformite.url-controle", () -> url);
		registre.add("app.identification.url-partenaire", () -> url);
	}

	private static HttpServer demarrer() {
		try {
			HttpServer serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
			serveur.setExecutor(Executors.newCachedThreadPool());
			serveur.createContext("/", RepriseDossierIT::repondre);
			serveur.start();
			return serveur;
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void repondre(HttpExchange echange) throws IOException {
		echange.getRequestBody().readAllBytes();
		String chemin = echange.getRequestURI().getPath();
		String reponse = partenaire.entrySet().stream().filter(e -> chemin.contains(e.getKey()))
				.map(Map.Entry::getValue).findFirst().orElse(null);
		byte[] corps = (reponse == null ? "" : "{" + reponse + "}").getBytes(StandardCharsets.UTF_8);
		echange.getResponseHeaders().add("Content-Type", "application/json");
		echange.sendResponseHeaders(reponse == null ? 500 : 200, corps.length == 0 ? -1 : corps.length);
		echange.getResponseBody().write(corps);
		echange.close();
	}

	@AfterAll
	static void arreter() {
		SERVEUR.stop(0);
	}

	@BeforeEach
	void partenaireFavorable() {
		partenaire(REUSSI, "\"resultat\":\"CORRESPONDANCE\"," + REUSSI, "AUCUNE_CORRESPONDANCE");
	}

	private static void partenaire(String piece, String selfie, String sanctions) {
		partenaire = Map.of("verifications-document", piece, "verifications-selfie", selfie, "sanctions-pep",
				"\"resultat\":\"" + sanctions + "\"");
	}

	private record Personne(String nom, String piece, String mobile, String paysAdresse, String nationalite) {

		Personne(String nom, String piece, String mobile) {
			this(nom, piece, mobile, "France", "FRANCE");
		}

		String json() {
			return """
					{"civilite":"Mme","nomNaissance":"%s","prenoms":"Camille","dateNaissance":"1990-05-14",
					"communeNaissance":"Lyon","paysNaissance":"FRANCE","nationalite":"%s","voie":"1 rue de Test",
					"codePostal":"69001","ville":"Lyon","paysAdresse":"%s","email":"%s@exemple.fr","mobile":"%s",
					"typePiece":"CARTE_NATIONALE_IDENTITE","numeroPiece":"%s","dateExpiration":"2034-01-01"}
					""".formatted(nom, nationalite, paysAdresse, mobile, mobile, piece);
		}
	}

	private MockHttpServletResponse appeler(MockHttpServletRequestBuilder requete, String corps) throws Exception {
		return http.perform(requete.contentType(MediaType.APPLICATION_JSON).content(corps)).andReturn().getResponse();
	}

	private MockHttpServletResponse saisir(String reference, Personne personne) throws Exception {
		return appeler(put("/dossiers/" + reference + "/identite"), personne.json());
	}

	private MockHttpServletResponse poster(String chemin, String corps) throws Exception {
		return appeler(post("/dossiers/" + chemin), corps);
	}

	private static String lire(MockHttpServletResponse reponse, String chemin) throws Exception {
		Object valeur = JsonPath.read(reponse.getContentAsString(StandardCharsets.UTF_8), chemin);
		return valeur == null ? null : valeur.toString();
	}

	/** Ouverture menée jusqu'à la signature ; code SMS demandé ou non. */
	private String ouverture(Personne personne, boolean codeDemande) throws Exception {
		String reference = UUID.randomUUID().toString();
		assertThat(saisir(reference, personne).getStatus()).isEqualTo(200);
		appeler(put("/dossiers/" + reference + "/controles"), "{\"sanctions\":\"OK\",\"pep\":\"OK\"}");
		if (codeDemande) {
			demanderLeCode(reference, "env-1");
		}
		return reference;
	}

	private MockHttpServletResponse demanderLeCode(String reference, String enveloppe) throws Exception {
		return poster(reference + "/signature/enveloppe", "{\"enveloppeId\":\"" + enveloppe + "\"}");
	}

	private String dernierSmsVers() {
		return base.queryForObject("select destinataire from message_test where canal = 'SMS'", String.class);
	}

	/** Nouvelle ouverture par une personne déjà connue : étape et référence données par le refus. */
	private String reprendre(Personne personne, String etapeAttendue) throws Exception {
		MockHttpServletResponse refus = saisir(UUID.randomUUID().toString(), personne);
		assertThat(refus.getStatus()).isEqualTo(409);
		assertThat(lire(refus, "$.code")).isEqualTo("OUVERTURE_EN_COURS");
		assertThat(lire(refus, "$.reprise.etape")).isEqualTo(etapeAttendue);
		return lire(refus, "$.reprise.reference");
	}

	private MockHttpServletResponse controles(String reprise) throws Exception {
		return poster(reprise + "/reprise/controles", "{\"casDeTest\":\"CONFORME\"}");
	}

	private MockHttpServletResponse piece(String reprise) throws Exception {
		return poster(reprise + "/reprise/piece", "{\"code\":\"PIECE_CONFORME_A_LA_SAISIE\"}");
	}

	private MockHttpServletResponse selfie(String reprise) throws Exception {
		return poster(reprise + "/reprise/selfie", "{\"code\":\"SELFIE_CONFORME\"}");
	}

	/** Contrôles, pièce et selfie validés ; étape où continuer. */
	private String valider(String reprise) throws Exception {
		assertThat(controles(reprise).getStatus()).isEqualTo(200);
		assertThat(piece(reprise).getStatus()).isEqualTo(200);
		MockHttpServletResponse selfie = selfie(reprise);
		assertThat(selfie.getStatus()).isEqualTo(200);
		return lire(selfie, "$.etape");
	}

	/** Toutes les colonnes du dossier, pour prouver qu'il n'a pas changé. */
	private String dossier(String reference) {
		return base.queryForObject("select d::text from dossier d where reference = ?", String.class, reference);
	}


	private int refusJournalises(String motif) {
		return base.queryForObject(
				"select count(*) from journal_securite where evenement = 'REPRISE_REFUSEE' and motif = ?",
				Integer.class, motif);
	}

	@Test
	@DisplayName("Fraude, code déjà demandé, jouée deux fois : étape pièce, dossier inchangé, SMS au mobile d'origine")
	void autrePieceEtAutreMobileDeuxFoisDeSuite() throws Exception {
		Personne cliente = new Personne("Alba", "AA000001", MOBILE_CLIENTE);
		Personne autre = new Personne("Alba", "ZZ000001", MOBILE_AUTRE);
		String reference = ouverture(cliente, true);
		String avant = dossier(reference);

		for (int essai = 0; essai < 2; essai++) {
			String reprise = reprendre(autre, "IDENTITE");
			assertThat(reprise).isNotEqualTo(reference);
			assertThat(controles(reprise).getStatus()).isEqualTo(200);
			assertThat(demanderLeCode(reprise, "env-fraude").getStatus()).isEqualTo(404);
			assertThat(dossier(reference)).isEqualTo(avant);
		}
		assertThat(dernierSmsVers()).isEqualTo(MOBILE_CLIENTE);

		// La vraie cliente reprend ensuite avec sa pièce : signature directe, puis nouveau code sur son mobile.
		assertThat(reprendre(cliente, "SIGNATURE")).isEqualTo(reference);
		poster(reference + "/signature/resultat", "{\"resultat\":\"CODE_EXPIRE\"}");
		base.update("update message_test set destinataire = 'aucun'");
		assertThat(demanderLeCode(reference, "env-2").getStatus()).isEqualTo(200);
		assertThat(dernierSmsVers()).isEqualTo(MOBILE_CLIENTE);
	}

	@Test
	@DisplayName("Fraude avant toute demande de code, jouée deux fois : le code de la cliente part sur son mobile")
	void autrePieceSansCodeDemande() throws Exception {
		Personne cliente = new Personne("Bruno", "AA000002", MOBILE_CLIENTE);
		String reference = ouverture(cliente, false);
		String avant = dossier(reference);

		for (int essai = 0; essai < 2; essai++) {
			String reprise = reprendre(new Personne("Bruno", "ZZ000002", MOBILE_AUTRE), "IDENTITE");
			assertThat(reprise).isNotEqualTo(reference);
			assertThat(controles(reprise).getStatus()).isEqualTo(200);
			assertThat(dossier(reference)).isEqualTo(avant);
		}
		assertThat(demanderLeCode(reference, "env-1").getStatus()).isEqualTo(200);
		assertThat(dernierSmsVers()).isEqualTo(MOBILE_CLIENTE);
		reprendre(new Personne("Bruno", "ZZ000002", MOBILE_AUTRE), "IDENTITE");
	}

	@Test
	@DisplayName("Même pièce et même identité, sans code demandé : pièce et selfie quand même")
	void memePieceSansCodeDemande() throws Exception {
		Personne cliente = new Personne("Celia", "AA000003", MOBILE_CLIENTE);
		assertThat(reprendre(cliente, "IDENTITE", ouverture(cliente, false))).isTrue();
	}

	private boolean reprendre(Personne personne, String etape, String referenceDuDossier) throws Exception {
		return !reprendre(personne, etape).equals(referenceDuDossier);
	}

	@Test
	@DisplayName("Pièce renouvelée puis validée : ancien code refusé, codes faux gardés, nouveau code au nouveau mobile")
	void pieceRenouveleeValidee() throws Exception {
		String ancienne = ouverture(new Personne("Denis", "AA000004", MOBILE_CLIENTE), true);
		poster(ancienne + "/signature/resultat", "{\"resultat\":\"CODE_FAUX\"}");
		String reprise = reprendre(new Personne("Denis", "BB000004", "0600000004"), "IDENTITE");

		assertThat(valider(reprise)).isEqualTo("SIGNATURE");

		// L'ancienne référence ne mène plus à rien, et l'ancien code n'est plus accepté.
		assertThat(poster(ancienne + "/signature/resultat", "{\"resultat\":\"SIGNATURE_VALIDE\"}").getStatus())
				.isEqualTo(404);
		assertThat(poster(reprise + "/signature/resultat", "{\"resultat\":\"SIGNATURE_VALIDE\"}").getStatus())
				.isEqualTo(409);
		MockHttpServletResponse signature = demanderLeCode(reprise, "env-2");
		assertThat(signature.getStatus()).isEqualTo(200);
		assertThat(lire(signature, "$.essaisRestants")).isEqualTo("2");
		assertThat(dernierSmsVers()).isEqualTo("0600000004");
		// Le renvoi autorisé après expiration reste disponible.
		assertThat(lire(poster(reprise + "/signature/resultat", "{\"resultat\":\"CODE_EXPIRE\"}"),
				"$.nouveauCodePossible")).isEqualTo("true");
		assertThat(demanderLeCode(reprise, "env-3").getStatus()).isEqualTo(200);
		assertThat(base.queryForObject("select numero_piece from dossier where reference = ?", String.class, reprise))
				.isEqualTo("BB000004");
	}

	@Test
	@DisplayName("Reprise validée sans code demandé : étape 4, puis code au nouveau mobile")
	void repriseValideeSansCode() throws Exception {
		ouverture(new Personne("Elsa", "AA000005", MOBILE_CLIENTE), false);
		String reprise = reprendre(new Personne("Elsa", "BB000005", "0600000005"), "IDENTITE");
		assertThat(valider(reprise)).isEqualTo("QUESTIONS");
		assertThat(demanderLeCode(reprise, "env-1").getStatus()).isEqualTo(200);
		assertThat(dernierSmsVers()).isEqualTo("0600000005");
	}

	@Test
	@DisplayName("Pays de l'adresse ou nationalité changés : étape 4 reposée, même si un code avait été demandé")
	void questionsReposees() throws Exception {
		ouverture(new Personne("Farid", "AA000006", MOBILE_CLIENTE), true);
		String suisse = reprendre(new Personne("Farid", "BB000006", MOBILE_CLIENTE, "Suisse", "FRANCE"), "IDENTITE");
		assertThat(valider(suisse)).isEqualTo("QUESTIONS");
		demanderLeCode(suisse, "env-2");
		assertThat(valider(
				reprendre(new Personne("Farid", "CC000006", MOBILE_CLIENTE, "Suisse", "UE_HORS_FRANCE"), "IDENTITE")))
				.isEqualTo("QUESTIONS");
	}

	@Test
	@DisplayName("Sanctions ou PEP positif : même identité, dossier annulé ; autre identité, dossier inchangé")
	void sanctionsPositives() throws Exception {
		String autrePersonne = ouverture(new Personne("Gaspard", "AA000007", MOBILE_CLIENTE), true);
		String avant = dossier(autrePersonne);
		int refus = refusJournalises("SANCTIONS");
		String reprise = reprendre(new Personne("Inconnu", "AA000007", MOBILE_AUTRE), "IDENTITE");
		String memeIdentite = reprendre(new Personne("Gaspard", "BB000007", MOBILE_CLIENTE), "IDENTITE");
		partenaire(REUSSI, REUSSI, "CORRESPONDANCE_SANCTIONS");

		MockHttpServletResponse differente = controles(reprise);
		assertThat(lire(differente, "$.suite")).isEqualTo("ANNULER");
		assertThat(dossier(autrePersonne)).isEqualTo(avant);
		assertThat(refusJournalises("SANCTIONS")).isEqualTo(refus + 1);
		assertThat(controles(reprise).getStatus()).isEqualTo(409); // reprise effacée

		partenaire(REUSSI, REUSSI, "CORRESPONDANCE_PEP");
		assertThat(lire(controles(memeIdentite), "$.suite")).isEqualTo("ANNULER");
		assertThat(base.queryForObject("select statut || '/' || motif_annulation from dossier where reference = ?",
				String.class, autrePersonne)).isEqualTo("ANNULE/CONTROLE_AUTOMATIQUE");
	}

	@Test
	@DisplayName("Pièce puis selfie refusés : dossier inchangé, reprise effacée, refus au journal sans donnée personnelle")
	void pieceOuSelfieRefuse() throws Exception {
		String reference = ouverture(new Personne("Hugo", "AA000008", MOBILE_CLIENTE), true);
		String avant = dossier(reference);
		Personne autre = new Personne("Hugo", "ZZ000008", MOBILE_AUTRE);

		partenaire(REFUSE, REUSSI, "AUCUNE_CORRESPONDANCE");
		String parLaPiece = reprendre(autre, "IDENTITE");
		controles(parLaPiece);
		assertThat(lire(piece(parLaPiece), "$.suite")).isEqualTo("ANNULER");
		assertThat(selfie(parLaPiece).getStatus()).isEqualTo(409);

		partenaire(REUSSI, "\"resultat\":\"NON_CORRESPONDANCE\"," + REFUSE, "AUCUNE_CORRESPONDANCE");
		String parLeSelfie = reprendre(autre, "IDENTITE");
		controles(parLeSelfie);
		piece(parLeSelfie);
		assertThat(lire(selfie(parLeSelfie), "$.suite")).isEqualTo("ANNULER");

		assertThat(dossier(reference)).isEqualTo(avant);
		assertThat(base.queryForObject("select count(*) from reprise_dossier where reference in (?, ?)", Integer.class,
				parLaPiece, parLeSelfie)).isZero();
		assertThat(refusJournalises("PIECE")).isPositive();
		assertThat(refusJournalises("SELFIE")).isPositive();
		assertThat(base.queryForObject("select count(*) from journal_securite j where j::text ~* 'hugo|000008|0666'",
				Integer.class)).isZero();
	}

	@Test
	@DisplayName("Étapes sautées ou partenaire sans réponse : refus, dossier inchangé, reprise encore possible")
	void etapesObligatoiresEtPartenaireSansReponse() throws Exception {
		String reference = ouverture(new Personne("Ines", "AA000009", MOBILE_CLIENTE), true);
		String avant = dossier(reference);
		String reprise = reprendre(new Personne("Ines", "BB000009", MOBILE_CLIENTE), "IDENTITE");

		assertThat(selfie(reprise).getStatus()).isEqualTo(409);
		assertThat(piece(reprise).getStatus()).isEqualTo(409);
		partenaire = Map.of();
		assertThat(controles(reprise).getStatus()).isEqualTo(503);
		partenaireFavorable();
		controles(reprise);
		partenaire = Map.of();
		assertThat(piece(reprise).getStatus()).isEqualTo(503);
		assertThat(dossier(reference)).isEqualTo(avant);

		partenaireFavorable();
		assertThat(valider(reprise)).isEqualTo("SIGNATURE");
	}

	@Test
	@DisplayName("Deux reprises du même dossier : elles ne s'écrasent pas ; validées ensemble, une seule l'emporte")
	void deuxReprisesEnParallele() throws Exception {
		ouverture(new Personne("Jules", "AA000010", MOBILE_CLIENTE), true);
		String premiere = reprendre(new Personne("Jules", "BB000010", "0600000101"), "IDENTITE");
		String seconde = reprendre(new Personne("Jules", "CC000010", "0600000102"), "IDENTITE");
		assertThat(premiere).isNotEqualTo(seconde);
		for (String reprise : List.of(premiere, seconde)) {
			controles(reprise);
			piece(reprise);
		}
		List<Callable<Integer>> validations = List.of(() -> selfie(premiere).getStatus(),
				() -> selfie(seconde).getStatus());
		try (ExecutorService executeur = Executors.newFixedThreadPool(2)) {
			List<Integer> statuts = executeur.invokeAll(validations).stream().map(f -> {
				try {
					return f.get();
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}).toList();
			assertThat(statuts).containsExactlyInAnyOrder(200, 409);
			String gagnante = statuts.get(0) == 200 ? "BB000010/0600000101" : "CC000010/0600000102";
			assertThat(base.queryForObject("select numero_piece || '/' || mobile from dossier where nom_naissance = 'Jules'",
					String.class)).isEqualTo(gagnante);
		}
	}

	@Test
	@DisplayName("Retour en arrière de la cliente dans sa propre ouverture : saisie corrigée ; verrouillée après le code")
	void correctionPendantSaPropreOuverture() throws Exception {
		String reference = ouverture(new Personne("Karim", "AA000011", MOBILE_CLIENTE), false);
		assertThat(saisir(reference, new Personne("Karim", "AA000111", "0600000011")).getStatus()).isEqualTo(200);
		appeler(put("/dossiers/" + reference + "/controles"), "{\"sanctions\":\"OK\",\"pep\":\"OK\"}");
		demanderLeCode(reference, "env-1");
		assertThat(dernierSmsVers()).isEqualTo("0600000011");
		String avant = dossier(reference);

		MockHttpServletResponse verrou = saisir(reference, new Personne("Karim", "ZZ000011", MOBILE_AUTRE));
		assertThat(verrou.getStatus()).isEqualTo(409);
		assertThat(lire(verrou, "$.reprise.reference")).isNotEqualTo(reference);
		assertThat(dossier(reference)).isEqualTo(avant);
	}

	@Test
	@DisplayName("Reprise de plus de 24 heures : plus valable, puis effacée")
	void repriseTropAncienne() throws Exception {
		ouverture(new Personne("Lina", "AA000012", MOBILE_CLIENTE), true);
		String reprise = reprendre(new Personne("Lina", "BB000012", MOBILE_CLIENTE), "IDENTITE");
		base.update("update reprise_dossier set creee_le = now() - interval '25 hours' where reference = ?", reprise);
		assertThat(controles(reprise).getStatus()).isEqualTo(409);
	}

	@Test
	@DisplayName("Convention déjà signée : pièce et selfie, puis suivi de l'ouverture ; l'identité signée ne change pas")
	void conventionSignee() throws Exception {
		String reference = ouverture(new Personne("Mona", "AA000013", MOBILE_CLIENTE), true);
		base.update("update dossier set statut = 'CREATION_A_RELANCER' where reference = ?", reference);
		String reprise = reprendre(new Personne("Mona", "BB000013", MOBILE_AUTRE), "IDENTITE");
		assertThat(valider(reprise)).isEqualTo("OUVERTURE");
		assertThat(base.queryForObject("select numero_piece || '/' || mobile from dossier where reference = ?",
				String.class, reprise)).isEqualTo("AA000013/" + MOBILE_CLIENTE);
	}

}
