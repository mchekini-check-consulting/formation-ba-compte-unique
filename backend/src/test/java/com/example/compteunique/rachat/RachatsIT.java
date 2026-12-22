package com.example.compteunique.rachat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.connexion.IdentifiantConnexion;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.execution.ExecutionDesOrdres;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.rachat.Rachats.Demande;
import com.example.compteunique.rachat.Rachats.Vue;
import com.example.compteunique.registre.Registre;

// AV-11 (CU-340) contre un vrai PostgreSQL et un vrai Kafka : migration conforme aux entités, demande signée une seule
// fois, nuit d'exécution → registre → paiement → compte courant ; deux rachats en même temps ne partagent pas
// l'abattement. Session, SMS et conformité simulés.
@SpringBootTest(properties = { "FONCTIONNALITE_RACHAT=true", "app.test.ordres-simules=true",
		"app.test.date-metier-modifiable=true", "app.test.execution-simulee=true",
		"spring.kafka.listener.auto-startup=true", "app.kafka.relais-ms=200", "app.rachats.virement-ms=500",
		"app.catalogue.verification-ms=1000000000", "spring.kafka.consumer.properties.metadata.max.age.ms=1000" })
@Testcontainers
class RachatsIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Container
	@ServiceConnection
	static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.0");

	private static final String JETON = "jeton-it";
	private static final String CODE = "123456";
	private static final String UC = "QZ0000000058";
	private static final String FE = FondsEuros.CODE;
	private static final Duration DELAI = Duration.ofSeconds(60);
	/** Chaque test a sa nuit : un jour métier ne s'exécute qu'une fois. */
	private static LocalDate jour = LocalDate.of(2026, 12, 1);

	@Autowired
	private Rachats service;
	@Autowired
	private RachatsControles controles;
	@Autowired
	private SuiviRachats suivi;
	@Autowired
	private CalculPaiements calcul;
	@Autowired
	private VirementsRachats virements;
	@Autowired
	private Registre registre;
	@Autowired
	private ExecutionDesOrdres execution;
	@Autowired
	private ModeDeGestion gestion;
	@Autowired
	private PositionsContrat positions;
	@Autowired
	private DateMetier dateMetier;
	@Autowired
	private DossierService dossiers;
	@Autowired
	private IdentifiantConnexionService identifiants;
	@Autowired
	private CompteRepository comptesEnBase;
	@Autowired
	private JdbcTemplate sql;

	@MockitoBean
	private CompteService comptes;
	@MockitoBean
	private CodesSms codes;
	@MockitoBean
	private ControleConformite conformite;

	private Long compteId;
	private UUID cliente;
	private String contrat;

	/** Cliente avec un compte à 0 € et une assurance vie de 9 ans : 50 000 € pour 40 000 € versés. */
	@BeforeEach
	void cliente() {
		jour = jour.plusDays(1).getDayOfWeek().getValue() > 5 ? jour.plusDays(3) : jour.plusDays(1);
		String reference = UUID.randomUUID().toString();
		String piece = "IT" + reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Rachat" + piece, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				piece, LocalDate.of(2034, 1, 1)));
		IdentifiantConnexion identifiant = identifiants.creer();
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "0, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero, identifiant.getId());
		compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		when(conformite.controlerRachat(any(), any())).thenReturn(new Verdict(Statut.VALIDE, null));

		contrat = "AV-TEST-" + reference.substring(0, 8).toUpperCase();
		gestion.initialiser(contrat, cliente, Produit.AV, null, "EQUILIBRE");
		sql.update("update gestion.contrat_gestion set mode = 'LIBRE', cree_le = timestamptz '2017-06-01 10:00:00+02' "
				+ "where numero_contrat = ?", contrat);
		dateMetier.changer(jour.atTime(9, 0), "Test CU-340");
		vl("25", jour.minusDays(1));
		positions.enregistrerPositionTest(contrat, FE, new BigDecimal("15000"), null);
		positions.enregistrerPositionTest(contrat, UC, null, new BigDecimal("1000"));
		vl("35", jour.minusDays(1));
		vl("35", jour);
	}

	@AfterEach
	void dateReelle() {
		dateMetier.revenirALaDateReelle("Test CU-340");
	}

	private void vl(String valeur, LocalDate date) {
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, 'UC rachat', 'A', 'A', 'PER|AV', 4, true, 0.1, 'actif',"
				+ " ?::numeric, ?, 'EUR', 'quotidienne', 'aucun', 'SG', now()) on conflict (code_isin) do update set"
				+ " valeur_liquidative = excluded.valeur_liquidative, date_vl = excluded.date_vl", UC, valeur, date);
		sql.update("delete from catalogue.historique_vl where date_vl = ? and support_id ="
				+ " (select id from catalogue.support where code_isin = ?)", date, UC);
		sql.update("insert into catalogue.historique_vl (support_id, valeur_liquidative, date_vl, source)"
				+ " select id, ?::numeric, ?, 'test' from catalogue.support where code_isin = ?", valeur, date, UC);
	}

	private Demande demande(String montant) {
		return new Demande(UUID.randomUUID(), contrat, new BigDecimal(montant), null, null);
	}

	private Vue racheter(Demande demande) {
		service.saisir(JETON, demande);
		controles.envoyerCode(JETON, demande.id());
		return service.signer(JETON, demande.id(), CODE);
	}

	private void nuit() {
		dateMetier.changer(LocalDateTime.of(jour.plusDays(1), java.time.LocalTime.of(2, 0)), "Test CU-340");
		execution.executer(jour.plusDays(1), UUID.randomUUID());
	}

	private long solde() {
		return sql.queryForObject("select solde_centimes from compte where id = ?", Long.class, compteId);
	}

	private long compter(String requete, Object... valeurs) {
		return sql.queryForObject(requete, Long.class, valeurs);
	}

	private void attendre(String quoi, BooleanSupplier condition) throws InterruptedException {
		long fin = System.nanoTime() + DELAI.toNanos();
		while (!condition.getAsBoolean()) {
			assertThat(System.nanoTime()).as(quoi).isLessThan(fin);
			Thread.sleep(200);
		}
	}

	@Test
	@DisplayName("Critères 1, 2, 11, 15 et 19 : signé deux fois, exécuté, lu par Kafka, versé une seule fois : 9 656 € sur le "
			+ "compte courant et dans ses opérations, primes nettes à 32 000 € ; relancer ne verse rien de plus")
	void deLaSignatureAuCompteCourant() throws InterruptedException {
		Demande demande = demande("10000");
		Vue vue = racheter(demande);
		assertThat(service.signer(JETON, demande.id(), CODE).id()).isEqualTo(vue.id());
		assertThat(vue.net()).isEqualByComparingTo("9656");
		assertThat(compter("select count(*) from ordres.ordre where numero_contrat = ?", contrat)).isEqualTo(2);

		nuit();
		attendre("virement du rachat", () -> solde() > 0);

		assertThat(solde()).isEqualTo(965_600L);
		assertThat(registre.primesNettes(contrat)).isEqualByComparingTo("32000");
		calcul.calculer(jour.plusDays(1));
		virements.verser();
		virements.verser();
		assertThat(solde()).isEqualTo(965_600L);
		assertThat(sql.queryForMap("select type, montant_centimes, emetteur from mouvement where compte_id = ?", compteId))
				.containsEntry("type", "RACHAT_EPARGNE").containsEntry("montant_centimes", 965_600L)
				.containsEntry("emetteur", contrat);
		assertThat(suivi.duContrat(contrat)).singleElement()
				.satisfies(s -> assertThat(s.virements().getFirst().verseLe()).isEqualTo(jour.plusDays(1)));
		assertThat(sql.queryForObject("select abattement_utilise from rachat.annee_fiscale where customer_id = ?",
				BigDecimal.class, cliente)).isEqualByComparingTo("2000");
	}

	@Test
	@DisplayName("Deux rachats signés au même moment : le même abattement n'est pas promis deux fois ; à l'exécution, l'abattement "
			+ "de l'année n'est jamais dépassé")
	void deuxRachatsSimultanes() throws InterruptedException {
		List<Demande> demandes = List.of(demande("20000"), demande("20000"));
		for (Demande d : demandes) {
			service.saisir(JETON, d);
			controles.envoyerCode(JETON, d.id());
		}

		List<String> resultats = demandes.stream().map(d -> CompletableFuture.supplyAsync(() -> {
			try {
				return service.signer(JETON, d.id(), CODE).statut().name();
			} catch (DemandeRefusee refus) {
				return refus.getMessage();
			}
		})).toList().stream().map(CompletableFuture::join).toList();

		// Le second voit l'abattement déjà réservé : nouveau récapitulatif avant de signer.
		assertThat(resultats).containsExactlyInAnyOrder("SIGNE", Rachats.RECAPITULATIF_CHANGE);
		Demande second = demandes.get(resultats.indexOf(Rachats.RECAPITULATIF_CHANGE));
		assertThat(racheter(second).abattementUtilise()).isEqualByComparingTo("600");

		nuit();
		attendre("deux virements", () -> compter("select count(*) from mouvement where compte_id = ?", compteId) == 2);
		assertThat(sql.queryForObject("select abattement_utilise from rachat.annee_fiscale where customer_id = ?",
				BigDecimal.class, cliente)).isEqualByComparingTo("4600");
	}

	@Test
	@DisplayName("Critères 16 et 18 : code faux enregistré sans aucun ordre ; PER, contrat d'une autre cliente ou vide : refus "
			+ "403 ou 409, jamais une erreur technique")
	void refusSansOrdreNiErreurTechnique() {
		Demande demande = demande("10000");
		service.saisir(JETON, demande);
		controles.envoyerCode(JETON, demande.id());
		assertThatThrownBy(() -> service.signer(JETON, demande.id(), "000000")).hasMessage(Rachats.CODE_INCORRECT);
		assertThat(sql.queryForObject("select codes_faux from rachat.demande_rachat where id = ?", Integer.class,
				demande.id())).isEqualTo(1);

		String autre = "AV-AUTRE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		gestion.initialiser(autre, UUID.randomUUID(), Produit.AV, null, "EQUILIBRE");
		String per = "PER-TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		gestion.initialiser(per, cliente, Produit.PER, null, "EQUILIBRE");
		for (String numero : new String[] { autre, "AV-INCONNU", "" }) {
			refus(numero, HttpStatus.FORBIDDEN);
		}
		refus(per, HttpStatus.CONFLICT);

		// Validation du rachat d'une autre cliente.
		sql.update("update rachat.demande_rachat set customer_id = ? where id = ?", UUID.randomUUID(), demande.id());
		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).isInstanceOfSatisfying(DemandeRefusee.class,
				refus -> assertThat(refus.getStatut()).isEqualTo(HttpStatus.FORBIDDEN));
		assertThat(compter("select count(*) from ordres.ordre where numero_contrat = ?", contrat)).isZero();
	}

	private void refus(String numero, HttpStatus statut) {
		Demande demande = new Demande(UUID.randomUUID(), numero, new BigDecimal("100"), null, null);
		Stream.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(() -> service.preparer(JETON, numero),
				() -> service.saisir(JETON, demande))
				.forEach(appel -> assertThatThrownBy(appel).isInstanceOfSatisfying(DemandeRefusee.class,
						refus -> assertThat(refus.getStatut()).isEqualTo(statut)));
	}

	@Test
	@DisplayName("Code expiré : demande abandonnée par la tâche de chaque minute, sans ordre")
	void codeExpire() {
		Demande demande = demande("10000");
		service.saisir(JETON, demande);
		controles.envoyerCode(JETON, demande.id());
		dateMetier.changer(jour.atTime(9, 30), "Test CU-340");

		service.abandonnerLesCodesExpires();

		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).hasMessage(Rachats.ABANDON);
		assertThat(compter("select count(*) from ordres.ordre where numero_contrat = ?", contrat)).isZero();
	}

}
