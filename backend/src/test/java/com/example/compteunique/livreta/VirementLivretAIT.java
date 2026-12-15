package com.example.compteunique.livreta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.OffsetDateTime;
import java.util.UUID;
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
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.livreta.VirementLivretAController.Code;
import com.example.compteunique.livreta.VirementLivretAController.Montant;
import com.example.compteunique.livreta.VirementLivretAService.Preparation;
import com.example.compteunique.livreta.VirementLivretAService.Virement;
import com.example.compteunique.messagerie.Canal;
import com.example.compteunique.messagerie.Messagerie;

// CU-41 contre un vrai PostgreSQL (migration V61, TEST-CLIENTE-A de db/demo, solde 1 240,50 €, avec un Livret A de
// 100 € créé pour le test) : montant refusé, code faux, puis bon code : compte courant débité (mouvement « Virement
// vers Livret A »), Livret A crédité, visible dans « Mon Livret A ». TEST-CLIENTE-B, sans Livret A, est refusée.
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/demo")
@Testcontainers
class VirementLivretAIT {

	private static final String MOT_DE_PASSE = "Demo-Connexion1!";
	private static final UUID CLIENTE_A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
	private static final Pattern CODE = Pattern.compile("(\\d{6})");

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private VirementLivretAController virements;

	@Autowired
	private MonLivretAController monLivretA;

	@Autowired
	private DemandeLivretARepository demandes;

	@Autowired
	private LivretARepository livrets;

	@Autowired
	private Messagerie messagerie;

	@Autowired
	private JdbcTemplate base;

	private String dernierCodeSms() {
		Matcher code = CODE.matcher(messagerie.dernier(Canal.SMS).orElseThrow().getTexte());
		assertThat(code.find()).isTrue();
		return code.group(1);
	}

	private long soldeCompte() {
		return base.queryForObject("select solde_centimes from compte where customer_id = ?", Long.class, CLIENTE_A);
	}

	private String refus(Runnable action) {
		return assertThrows(DemandeRefusee.class, action::run).getMessage();
	}

	@Test
	void virementDuCompteCourantVersLeLivretA() {
		Long dossier = base.queryForObject("select dossier_id from compte where customer_id = ?", Long.class,
				CLIENTE_A);
		Long compte = base.queryForObject("select id from compte where customer_id = ?", Long.class, CLIENTE_A);
		OffsetDateTime ouvertLe = OffsetDateTime.now().minusMonths(1);
		DemandeLivretA demande = demandes.save(new DemandeLivretA(dossier, CLIENTE_A, true, ouvertLe));
		livrets.save(new LivretA("LA-TEST0041", demande, compte, 10_000L, ouvertLe));

		String jeton = connexion.connecter("TEST-CLIENTE-A", MOT_DE_PASSE, null).jetonSession();
		long avant = soldeCompte();
		Preparation preparation = virements.preparer(jeton);
		assertEquals(avant, preparation.soldeDisponibleCentimes());
		assertEquals(2_295_000L - 10_000L, preparation.versableCentimes());

		assertEquals(VirementLivretAService.MINIMUM, refus(() -> virements.demander(jeton, new Montant("5"))));
		assertEquals(VirementLivretAService.SOLDE_INSUFFISANT,
				refus(() -> virements.demander(jeton, new Montant("20000"))));

		Virement enAttente = virements.demander(jeton, new Montant("150,50"));
		assertEquals(VirementLivretA.EN_ATTENTE, enAttente.statut());
		assertEquals(25_050L, enAttente.nouveauSoldeCentimes());
		String code = dernierCodeSms();
		assertThat(messagerie.dernier(Canal.SMS).orElseThrow().getTexte()).contains("150,50 €");
		String faux = code.equals("000000") ? "111111" : "000000";
		assertEquals(VirementLivretAService.CODE_INCORRECT,
				refus(() -> virements.confirmer(jeton, enAttente.id(), new Code(faux))));
		assertEquals(avant, soldeCompte());

		Virement effectue = virements.confirmer(jeton, enAttente.id(), new Code(code));
		assertEquals(VirementLivretA.EFFECTUE, effectue.statut());
		assertEquals(25_050L, effectue.nouveauSoldeCentimes());
		assertEquals(avant - 15_050L, soldeCompte());
		assertEquals(1, base.queryForObject(
				"select count(*) from mouvement where libelle = ? and montant_centimes = 15050", Integer.class,
				VirementLivretAService.LIBELLE_MOUVEMENT));
		assertEquals(25_050L, monLivretA.monLivret(jeton).soldeCentimes());
		assertEquals("EFFECTUE", base.queryForObject("select statut from virement_livret_a where id = ?",
				String.class, effectue.id()));

		// Une autre cliente ne voit pas ce virement et n'a pas de Livret A.
		String jetonB = connexion.connecter("TEST-CLIENTE-B", MOT_DE_PASSE, null).jetonSession();
		assertEquals(VirementLivretAService.SANS_LIVRET_A, refus(() -> virements.preparer(jetonB)));
		assertEquals(VirementLivretAService.SANS_LIVRET_A,
				refus(() -> virements.confirmer(jetonB, effectue.id(), new Code(code))));
	}

	@Test
	void exigeUneSession() {
		assertThrows(ClienteNonConnecteeException.class, () -> virements.preparer(null));
	}

}
