package com.example.compteunique.livreta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.documents.DocumentsController;
import com.example.compteunique.documents.MesDocuments.Copie;
import com.example.compteunique.documents.MesDocuments.DocumentIntrouvable;
import com.example.compteunique.documents.MesDocuments.Resume;
import com.example.compteunique.dossier.Dossier.Coordonnees;
import com.example.compteunique.livreta.LivretAController.Confirmation;
import com.example.compteunique.livreta.LivretAController.Eligibilite;
import com.example.compteunique.livreta.LivretAController.ResultatControle;
import com.example.compteunique.livreta.LivretAController.ResultatInterrogation;
import com.example.compteunique.livreta.MonLivretAService.MonLivretA;
import com.example.compteunique.livreta.SignatureLivretAController.CodeSignature;
import com.example.compteunique.livreta.VersementInitialLivretAController.VersementInitial;
import com.example.compteunique.messagerie.Canal;
import com.example.compteunique.messagerie.Messagerie;

// CU-34 contre un vrai PostgreSQL (migration V46, compte de test de db/demo : TEST-CLIENTE-A, solde 1 240,50 €) :
// signature refusée sans code ou avec un code faux, puis code correct : versement initial débité du compte courant
// (mouvement « Versement initial Livret A »), Livret A créé avec ce solde, demande signée ; une nouvelle demande est
// ensuite refusée (un seul Livret A). Copie de la convention signée dans « Mes documents » (migration V49), lisible
// par la seule cliente.
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/demo")
@Testcontainers
class SignatureLivretAIT {

	private static final String MOT_DE_PASSE = "Demo-Connexion1!";
	private static final Pattern CODE = Pattern.compile("(\\d{6})");

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private LivretAController livretA;

	@Autowired
	private QuestionsLivretAController questions;

	@Autowired
	private VersementInitialLivretAController versements;

	@Autowired
	private SignatureLivretAController signatures;

	@Autowired
	private Messagerie messagerie;

	@Autowired
	private DocumentsController documents;

	@Autowired
	private MonLivretAController monLivretA;

	@Autowired
	private JdbcTemplate base;

	private String dernierCodeSms() {
		Matcher code = CODE.matcher(messagerie.dernier(Canal.SMS).orElseThrow().getTexte());
		assertThat(code.find()).isTrue();
		return code.group(1);
	}

	private long solde() {
		return base.queryForObject("select solde_centimes from compte where customer_id = '00000000-0000-4000-8000-00000000000a'",
				Long.class);
	}

	private String refus(String jeton, String reference, String code) {
		return assertThrows(DemandeRefusee.class,
				() -> signatures.signer(jeton, reference, new CodeSignature(code))).getMessage();
	}

	@Test
	void conventionSigneeVersementDebiteLivretAOuvert() {
		String jeton = connexion.connecter("TEST-CLIENTE-A", MOT_DE_PASSE, null).jetonSession();
		Coordonnees coordonnees = livretA.identite(jeton).identite().coordonnees();
		ControleIdentiteVue controle = livretA.confirmerIdentite(jeton, new Confirmation(coordonnees, true)).getBody();
		livretA.resultatControle(jeton, controle.reference(),
				new ResultatControle(ResultatSanctions.AUCUNE_CORRESPONDANCE, 1));
		QuestionnaireExemple.rempli(questions, jeton);
		String reference = livretA.demander(jeton, new Eligibilite(true, true)).getBody().reference();
		livretA.reponseFiscale(jeton, reference, new ResultatInterrogation("interro", ReponseFiscale.AUCUN_LIVRET_A));

		// Prérequis : versement initial choisi.
		assertThrows(DemandeRefusee.class, () -> signatures.envoyerCode(jeton, reference));
		versements.choisir(jeton, reference, new VersementInitial("150,50"));
		long avant = solde();

		assertEquals(SignatureLivretAService.CODE_REQUIS, refus(jeton, reference, "123456"));
		DemandeLivretAVue codeEnvoye = signatures.envoyerCode(jeton, reference);
		assertThat(codeEnvoye.signature().codeEnvoyeLe()).isNotNull();
		String code = dernierCodeSms();
		String faux = code.equals("000000") ? "111111" : "000000";
		assertEquals(SignatureLivretAService.CODE_INCORRECT, refus(jeton, reference, faux));
		assertEquals(avant, solde());

		DemandeLivretAVue signee = signatures.signer(jeton, reference, new CodeSignature(code));
		assertEquals(StatutDemandeLivretA.SIGNEE, signee.statut());
		assertThat(signee.livret().numero()).matches("LA-[0-9A-F]{8}");
		assertEquals(15_050L, signee.livret().soldeCentimes());
		assertEquals(DemandeLivretAVue.SIGNEE.formatted(signee.livret().numero(), "150,50 €"), signee.message());

		// Compte courant débité, mouvement enregistré, Livret A en base avec la convention signée.
		assertEquals(avant - 15_050L, solde());
		assertEquals(1, base.queryForObject(
				"select count(*) from mouvement where libelle = ? and montant_centimes = 15050", Integer.class,
				SignatureLivretAService.LIBELLE_MOUVEMENT));
		assertEquals(ConventionLivretA.EMPREINTE, base.queryForObject(
				"select convention_empreinte from livret_a where numero = ?", String.class, signee.livret().numero()));

		// Copie de la convention signée dans « Mes documents », visible par la seule cliente.
		List<Resume> mesDocuments = documents.lister(jeton);
		assertEquals(1, mesDocuments.size());
		assertEquals(ConventionLivretA.TITRE, mesDocuments.get(0).titre());
		Copie copie = documents.lire(jeton, mesDocuments.get(0).reference());
		assertThat(copie.contenu()).startsWith(ConventionLivretA.TEXTE)
				.contains("Livret A n° " + signee.livret().numero()).contains("Versement initial : 150,50 €");
		assertEquals(ConventionLivretA.VERSION, copie.version());
		String autreCliente = connexion.connecter("TEST-CLIENTE-B", MOT_DE_PASSE, null).jetonSession();
		assertThat(documents.lister(autreCliente)).isEmpty();
		assertThrows(DocumentIntrouvable.class, () -> documents.lire(autreCliente, copie.reference()));

		// CU-37 : « Mon Livret A » de la seule cliente, solde mis à jour à l'ouverture, plafond restant.
		MonLivretA monLivret = monLivretA.monLivret(jeton);
		assertEquals(signee.livret().numero(), monLivret.numero());
		assertEquals(15_050L, monLivret.soldeCentimes());
		assertEquals(signee.livret().ouvertLe().toInstant(), monLivret.soldeMisAJourLe().toInstant());
		assertEquals(ParametresLivretA.DATE_EFFET, monLivret.tauxDateEffet());
		assertEquals(2_295_000L - 15_050L, monLivret.versableCentimes());
		assertEquals(0L, monLivret.interetsAcquisCentimes());
		assertEquals(MonLivretAController.SANS_LIVRET_A,
				assertThrows(DemandeRefusee.class, () -> monLivretA.monLivret(autreCliente)).getMessage());

		// La demande relue par l'écran montre le Livret A ouvert ; il ne peut plus être signé ni redemandé.
		assertEquals(signee.livret(), livretA.etat(jeton).demande().livret());
		assertEquals(SignatureLivretAService.HORS_ETAPE, refus(jeton, reference, code));
		assertEquals(LivretAService.LIVRET_A_DETENU,
				assertThrows(DemandeRefusee.class, () -> livretA.demander(jeton, new Eligibilite(true, true)))
						.getMessage());
	}

}
