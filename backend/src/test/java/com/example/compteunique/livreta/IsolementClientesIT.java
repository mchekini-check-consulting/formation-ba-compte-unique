package com.example.compteunique.livreta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.documents.DocumentsController;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.Dossier.Coordonnees;
import com.example.compteunique.livreta.LivretAController.Confirmation;
import com.example.compteunique.livreta.LivretAController.Eligibilite;
import com.example.compteunique.livreta.LivretAController.NouvellePiece;
import com.example.compteunique.livreta.LivretAController.ResultatControle;
import com.example.compteunique.livreta.LivretAController.ResultatInterrogation;
import com.example.compteunique.livreta.SignatureLivretAController.CodeSignature;
import com.example.compteunique.livreta.VersementInitialLivretAController.VersementInitial;
import com.example.compteunique.messagerie.Canal;
import com.example.compteunique.messagerie.Messagerie;

import jakarta.servlet.http.Cookie;

// CU-38 (US-27) contre un vrai PostgreSQL, par les vraies adresses HTTP : une cliente ne voit jamais le compte, le
// Livret A ni les documents d'une autre. La cliente « titulaire » (TEST-CLIENTE-A) ouvre et signe son Livret A ; la
// cliente « curieuse » (TEST-CLIENTE-B) rejoue chaque adresse avec les identifiants de la titulaire. Chaque refus
// doit être exactement la réponse obtenue avec un identifiant inventé (même code, même texte) : rien n'indique que
// le compte, le livret ou le document existe. La titulaire n'est pas touchée (aucun code SMS, aucun changement).
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/demo")
@AutoConfigureMockMvc
@Testcontainers
class IsolementClientesIT {

	private static final String MOT_DE_PASSE = "Demo-Connexion1!";
	private static final Pattern CODE = Pattern.compile("(\\d{6})");
	private static final String INVENTE = "REF-INVENTEE-0000";
	private static final String COMPTE_INVENTE = "999999999";

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private CompteService comptes;

	@Autowired
	private LivretAController livretA;

	@Autowired
	private QuestionsLivretAController questions;

	@Autowired
	private VersementInitialLivretAController versements;

	@Autowired
	private SignatureLivretAController signatures;

	@Autowired
	private DocumentsController documents;

	@Autowired
	private Messagerie messagerie;

	private String seConnecter(String identifiant) {
		return connexion.connecter(identifiant, MOT_DE_PASSE, null).jetonSession();
	}

	/** Titulaire : identité contrôlée, demande signée, Livret A ouvert et convention dans « Mes documents ». */
	private record Titulaire(String jeton, String controle, String demande, String compte, String document) {
	}

	private Titulaire livretASigne() {
		String jeton = seConnecter("TEST-CLIENTE-A");
		Coordonnees coordonnees = livretA.identite(jeton).identite().coordonnees();
		String controle = livretA.confirmerIdentite(jeton, new Confirmation(coordonnees, true)).getBody().reference();
		livretA.resultatControle(jeton, controle, new ResultatControle(ResultatSanctions.AUCUNE_CORRESPONDANCE, 1));
		QuestionnaireExemple.rempli(questions, jeton);
		String demande = livretA.demander(jeton, new Eligibilite(true, true)).getBody().reference();
		livretA.reponseFiscale(jeton, demande, new ResultatInterrogation("interro", ReponseFiscale.AUCUN_LIVRET_A));
		versements.choisir(jeton, demande, new VersementInitial("100,00"));
		signatures.envoyerCode(jeton, demande);
		Matcher code = CODE.matcher(messagerie.dernier(Canal.SMS).orElseThrow().getTexte());
		assertThat(code.find()).isTrue();
		signatures.signer(jeton, demande, new CodeSignature(code.group(1)));
		String compte = comptes.mesComptes(jeton).get(0).getId().toString();
		String document = documents.lister(jeton).get(0).reference();
		return new Titulaire(jeton, controle, demande, compte, document);
	}

	/** Réponse complète (code HTTP et contenu) d'une adresse appelée avec la session de la cliente. */
	private String reponse(AbstractMockHttpServletRequestBuilder<?> requete, String jeton) throws Exception {
		MvcResult resultat = http.perform(requete.cookie(new Cookie(ConnexionController.COOKIE_SESSION, jeton)))
				.andReturn();
		return resultat.getResponse().getStatus() + " " + resultat.getResponse().getContentAsString();
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder requete, String corps) {
		return requete.contentType(MediaType.APPLICATION_JSON).content(corps);
	}

	/** Refus identique avec l'identifiant de la titulaire et avec un identifiant inventé : 404, rien de révélé. */
	private void refuseCommeInexistant(String jeton, String vrai, String invente,
			Function<String, AbstractMockHttpServletRequestBuilder<?>> adresse) throws Exception {
		String avecVrai = reponse(adresse.apply(vrai), jeton);
		assertThat(avecVrai).startsWith("404 ");
		assertEquals(reponse(adresse.apply(invente), jeton), avecVrai);
	}

	@Test
	void uneClienteNAccedeJamaisAuCompteNiAuLivretNiAuxDocumentsDUneAutre() throws Exception {
		Titulaire titulaire = livretASigne();
		String curieuse = seConnecter("TEST-CLIENTE-B");
		OffsetDateTime dernierSms = messagerie.dernier(Canal.SMS).orElseThrow().getEnvoyeLe();

		// Critère 2 : compte courant de la titulaire.
		refuseCommeInexistant(curieuse, titulaire.compte(), COMPTE_INVENTE, id -> get("/comptes/" + id));
		refuseCommeInexistant(curieuse, titulaire.compte(), COMPTE_INVENTE, id -> get("/comptes/" + id + "/versements"));

		// Critère 3 : documents de la titulaire (convention signée du Livret A).
		refuseCommeInexistant(curieuse, titulaire.document(), INVENTE, ref -> get("/documents/" + ref));

		// Critères 1 et 3 : chaque étape de la demande de Livret A de la titulaire, rejouée par la curieuse.
		refuseCommeInexistant(curieuse, titulaire.demande(), INVENTE,
				ref -> post("/livret-a/demandes/" + ref + "/code"));
		refuseCommeInexistant(curieuse, titulaire.demande(), INVENTE,
				ref -> json(post("/livret-a/demandes/" + ref + "/signature"), "{\"code\":\"123456\"}"));
		refuseCommeInexistant(curieuse, titulaire.demande(), INVENTE,
				ref -> json(post("/livret-a/demandes/" + ref + "/versement-initial"), "{\"montant\":\"10,00\"}"));
		refuseCommeInexistant(curieuse, titulaire.demande(), INVENTE,
				ref -> json(post("/livret-a/demandes/" + ref + "/reponse-fiscale"),
						"{\"interrogationId\":\"i\",\"resultat\":\"AUCUN_LIVRET_A\"}"));
		refuseCommeInexistant(curieuse, titulaire.demande(), INVENTE,
				ref -> json(post("/livret-a/demandes/" + ref + "/suite"), "{\"choix\":\"CLOTURE_PAR_CLIENTE\"}"));
		refuseCommeInexistant(curieuse, titulaire.demande(), INVENTE,
				ref -> multipart("/livret-a/demandes/" + ref + "/certificats").file(
						new MockMultipartFile("fichier", "certificat.pdf", "application/pdf", new byte[] { 1, 2, 3, 4 })));
		refuseCommeInexistant(curieuse, titulaire.controle(), INVENTE,
				ref -> json(post("/livret-a/identite/" + ref + "/resultat"),
						"{\"resultat\":\"AUCUNE_CORRESPONDANCE\",\"tentatives\":1}"));

		// Solde et intérêts : « Mon Livret A » ne prend aucun identifiant, la curieuse n'y voit que l'absence du sien.
		String monLivret = reponse(get("/livret-a/mon-livret"), curieuse);
		assertThat(monLivret).startsWith("404 ").contains(MonLivretAController.SANS_LIVRET_A).doesNotContain("LA-");
		assertNull(livretA.etat(curieuse).demande());

		// La titulaire n'a été touchée par aucune tentative : pas de code SMS, livret toujours signé, convention lisible.
		assertEquals(dernierSms, messagerie.dernier(Canal.SMS).orElseThrow().getEnvoyeLe());
		assertEquals(StatutDemandeLivretA.SIGNEE, livretA.etat(titulaire.jeton()).demande().statut());
		assertThat(reponse(get("/livret-a/mon-livret"), titulaire.jeton())).startsWith("200 ");
		assertThat(reponse(get("/documents/" + titulaire.document()), titulaire.jeton())).startsWith("200 ");
		assertThat(reponse(get("/comptes/" + titulaire.compte()), titulaire.jeton())).startsWith("200 ");
	}

	@Test
	void lesVerificationsDePieceDUneAutreClienteSontIntrouvables() throws Exception {
		String jetonPiece = seConnecter("TEST-CLIENTE-PIECE");
		Coordonnees coordonnees = livretA.identite(jetonPiece).identite().coordonnees();
		String controle = livretA.confirmerIdentite(jetonPiece, new Confirmation(coordonnees, true)).getBody()
				.reference();
		livretA.resultatControle(jetonPiece, controle,
				new ResultatControle(ResultatSanctions.AUCUNE_CORRESPONDANCE, 1));
		PieceLivretAVue piece = livretA.soumettrePiece(jetonPiece,
				new NouvellePiece(TypePiece.PASSEPORT, "18AB12345", LocalDate.of(2036, 3, 1))).getBody();
		String curieuse = seConnecter("TEST-CLIENTE-B");

		refuseCommeInexistant(curieuse, piece.reference(), INVENTE,
				ref -> json(post("/livret-a/piece/" + ref + "/document"), "{\"resultat\":\"VERIFIE\",\"tentatives\":1}"));
		refuseCommeInexistant(curieuse, piece.reference(), INVENTE,
				ref -> json(post("/livret-a/piece/" + ref + "/selfie"),
						"{\"resultat\":\"CORRESPONDANCE\",\"score\":96,\"tentatives\":1}"));

		// La vérification de la titulaire de la pièce n'a pas bougé.
		assertEquals(StatutPieceLivretA.PIECE_A_VERIFIER, livretA.piece(jetonPiece).verification().statut());
	}

}
