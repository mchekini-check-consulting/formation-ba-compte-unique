package com.example.compteunique.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.errors.TopicExistsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaOperations;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.backoffice.EvenementRecu;
import com.example.compteunique.backoffice.JournalBackOffice;
import com.example.compteunique.catalogue.CatalogueTestController;
import com.example.compteunique.catalogue.ChargementCatalogue;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;
import com.example.compteunique.execution.BouchonSocieteDeGestion.Scenario;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.ordres.StatutOrdre;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.versement.RemboursementRepository;

// CU-377 (TECH-09) : la chaîne contre un vrai PostgreSQL et un vrai Kafka jetables (Testcontainers) : migration V40,
// « catalogue mis à jour » publié par l'outbox, lu par le groupe execution, ordres exécutés, événements publiés.
@SpringBootTest(properties = { "app.test.date-metier-modifiable=true", "app.test.execution-simulee=true",
		"app.test.ordres-simules=true", "spring.kafka.listener.auto-startup=true", "app.kafka.relais-ms=200",
		"app.catalogue.verification-ms=1000000000", "spring.kafka.consumer.properties.metadata.max.age.ms=1000" })
@Testcontainers
class ExecutionIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Container
	@ServiceConnection
	static KafkaContainer kafkaConteneur = new KafkaContainer("apache/kafka:4.1.0");

	private static final Duration DELAI = Duration.ofSeconds(60);
	private static final String UC = "QZ0000000017";

	@Autowired
	private OrdresService ordres;
	@Autowired
	private PositionsContrat positions;
	@Autowired
	private ChargementCatalogue catalogue;
	@Autowired
	private CatalogueTestController pageCatalogue;
	@Autowired
	private DateMetier dateMetier;
	@Autowired
	private ExecutionDuJourRepository jours;
	@Autowired
	private ExecutionOrdreRepository executions;
	@Autowired
	private OrdreNetRepository nets;
	@Autowired
	private BouchonSocieteDeGestion bouchon;
	@Autowired
	private JournalBackOffice journal;
	@Autowired
	private AlertesEquipe alertes;

	@Autowired
	private RemboursementRepository remboursements;
	@Autowired
	private Evenements evenements;
	@Autowired
	private ConfigurationKafka configuration;
	@Autowired
	private KafkaOperations<String, String> kafka;
	@Autowired
	private JdbcTemplate sql;
	@Autowired
	private OrdresExecutes ordresExecutes;
	@Autowired
	private Registre registre;

	@BeforeEach
	void topicsEtSupport() throws InterruptedException {
		try (Admin admin = Admin
				.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaConteneur.getBootstrapServers()))) {
			for (Topic topic : List.of(Topic.ORDRES, Topic.CATALOGUE, Topic.ORDRES_EXECUTES, Topic.MOUVEMENTS,
					Topic.PROFIL_CLIENT)) {
				for (String nom : List.of(configuration.nom(topic), configuration.topicErreurs(configuration.nom(topic)))) {
					creer(admin, nom);
				}
			}
		}
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, 'UC', 'A', 'A', 'PER|AV', 4, true, 0.1, 'actif', 25,"
				+ " date '2026-12-01', 'EUR', 'quotidienne', 'aucun', 'SG', now()) on conflict do nothing", UC);
		vl("2026-12-01", "25.00");
	}

	private static void creer(Admin admin, String nom) throws InterruptedException {
		try {
			admin.createTopics(List.of(new NewTopic(nom, 1, (short) 1))).all().get();
		} catch (ExecutionException e) {
			if (!(e.getCause() instanceof TopicExistsException)) {
				throw new IllegalStateException("Création du topic " + nom + " impossible", e);
			}
		}
	}

	private void vl(String date, String valeur) {
		sql.update("insert into catalogue.historique_vl (support_id, valeur_liquidative, date_vl, source)"
				+ " select id, ?::numeric, ?::date, 'test' from catalogue.support where code_isin = ?"
				+ " on conflict do nothing", valeur, date, UC);
	}

	private void heure(int jour, int heure) {
		dateMetier.changer(LocalDateTime.of(2026, 12, jour, heure, 0), "Test CU-377");
	}

	private Ordre passer(String contrat, TypeOrdre type, String depart, String arrivee, String montant) {
		return ordres.passer(new DemandeOrdre(UUID.randomUUID(), contrat, type, depart, arrivee,
				new BigDecimal(montant))).ordre();
	}

	private Ordre relire(Ordre ordre) {
		return ordres.derniers().stream().filter(o -> o.getId().equals(ordre.getId())).findFirst().orElseThrow();
	}

	private void lancerEtAttendre(LocalDate jour) {
		catalogue.publierMisAJour();
		await().atMost(DELAI).until(() -> jours.findByDateMetier(jour).map(j -> j.getFin() != null).orElse(false));
	}

	@Test
	@DisplayName("Chaîne réelle : catalogue mis à jour → ordres exécutés et nets compensés → événements publiés ; relancée "
			+ "le même jour, sans effet ; puis un rejet le lendemain publié (V9)")
	void chaineReelle() {
		heure(1, 10);
		Ordre achat = passer("AV-TEST-IT1", TypeOrdre.VERSEMENT, null, UC, "1000");
		Ordre fonds = passer("PER-TEST-IT1", TypeOrdre.VERSEMENT, null, FondsEuros.CODE, "300");
		heure(2, 3);

		lancerEtAttendre(LocalDate.of(2026, 12, 2));

		assertThat(relire(achat).getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(relire(achat).getPartsReelles()).isEqualByComparingTo("40");
		assertThat(relire(fonds).getMontantReel()).isEqualByComparingTo("300");
		Long id = jours.findByDateMetier(LocalDate.of(2026, 12, 2)).orElseThrow().getId();
		assertThat(nets.findByExecutionIdOrderByCodeSupport(id)).singleElement()
				.satisfies(n -> assertThat(n.getMontant()).isEqualByComparingTo("1000"));
		assertThat(executions.findByExecutionIdOrderByNumeroContratAscCodeSupportAsc(id)).hasSize(2);
		await().atMost(DELAI).until(() -> journal.derniers().stream().map(EvenementRecu::getType)
				.filter("ExecutionDuJourTerminee"::equals).count() == 1);
		assertThat(journal.derniers()).filteredOn(r -> r.getType().equals("OrdreExecute"))
				.extracting(EvenementRecu::getCle).containsExactlyInAnyOrder("AV-TEST-IT1", "PER-TEST-IT1");

		// Relance le même jour : sans effet.
		Ordre autre = passer("AV-TEST-IT1", TypeOrdre.VERSEMENT, null, UC, "10");
		catalogue.publierMisAJour();
		await().during(Duration.ofSeconds(3)).atMost(DELAI)
				.until(() -> relire(autre).getStatut() == StatutOrdre.DEMANDE);

		// Lendemain : support suspendu, versement rejeté et « OrdreRejete » publié. V9 (PO 02/12/2026) : plus d'alerte
		// « à rembourser à la main » ; un contrat de test n'a rien débité, donc rien à rembourser.
		bouchon.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC));
		heure(3, 3);
		vl("2026-12-02", "25.00");
		lancerEtAttendre(LocalDate.of(2026, 12, 3));
		assertThat(relire(autre).getStatut()).isEqualTo(StatutOrdre.REJETE);
		await().atMost(DELAI).until(() -> journal.derniers().stream()
				.anyMatch(r -> r.getType().equals("OrdreRejete") && "AV-TEST-IT1".equals(r.getCle())));
		assertThat(alertes.dernieres()).noneSatisfy(a -> assertThat(a.getMessage()).contains("AV-TEST-IT1"));
		assertThat(remboursements.findByNumeroContrat("AV-TEST-IT1")).isEmpty();
		bouchon.choisir(new Scenario(ReponseSimulee.ACCEPTATION, null));
		// CU-378 : le registre a ajouté le mouvement de l'ordre exécuté ; le versement rejeté n'en ajoute pas.
		await().atMost(DELAI)
				.until(() -> positions.encours("AV-TEST-IT1", UC).compareTo(new BigDecimal("1000")) == 0);
		// PO 04/12/2026 (suivi, « Versé le … ») : le mouvement du registre retrouve son ordre d'origine (index V48).
		var versement = registre.versements("AV-TEST-IT1").getFirst();
		assertThat(ordresExecutes.ordresDesEvenements(List.of(versement.evenementOrigine())))
				.containsEntry(versement.evenementOrigine(), achat.getId());
	}

	@Test
	@DisplayName("TECH-18 (D3) : catalogue chargé tard (12 h 45) → l'exécution du jour ne prend pas l'ordre demandé "
			+ "après 12 h, qui reste pour la nuit du prochain jour ouvré")
	void chargementTardif() {
		dateMetier.changer(LocalDateTime.of(2026, 12, 4, 10, 0), "Test TECH-18");
		Ordre avantMidi = passer("AV-TEST-IT3", TypeOrdre.VERSEMENT, null, UC, "100");
		dateMetier.changer(LocalDateTime.of(2026, 12, 4, 12, 30), "Test TECH-18");
		Ordre apresMidi = passer("AV-TEST-IT3", TypeOrdre.VERSEMENT, null, UC, "200");
		assertThat(avantMidi.getDateExecutionPrevue()).isEqualTo(LocalDate.of(2026, 12, 4));
		assertThat(apresMidi.getDateExecutionPrevue()).isEqualTo(LocalDate.of(2026, 12, 7));

		dateMetier.changer(LocalDateTime.of(2026, 12, 4, 12, 45), "Test TECH-18");
		catalogue.deposer("catalogue_uc_2026-12-04.csv", "code_isin;nom;type;categorie;produits_ouverts;niveau_risque;"
				+ "cote;frais_support_pct;statut;valeur_liquidative;date_vl;devise;periodicite_vl;label;societe_gestion\n"
				+ UC + ";UC;A;A;PER|AV;4;oui;0.1;actif;20.00;2026-12-04;EUR;quotidienne;aucun;SG\n");
		pageCatalogue.lancer(); // comme la testeuse : « Lancer le batch » de /test/catalogue
		await().atMost(DELAI).until(() -> jours.findByDateMetier(LocalDate.of(2026, 12, 4))
				.map(j -> j.getFin() != null).orElse(false));

		assertThat(relire(avantMidi).getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(relire(avantMidi).getPartsReelles()).isEqualByComparingTo("5");
		assertThat(relire(apresMidi).getStatut()).isEqualTo(StatutOrdre.DEMANDE);
		dateMetier.revenirALaDateReelle("Test TECH-18");
	}

	@Test
	@DisplayName("Message en échec : lu par le groupe execution, il part dans la file .dlt et une alerte est créée")
	void messageEnEchec() {
		kafka.send(configuration.nom(Topic.CATALOGUE), "cle-invalide", "illisible");

		await().atMost(DELAI).until(() -> evenements.derniersEnErreur().stream()
				.anyMatch(e -> e.getGroupe().equals(configuration.groupe("execution"))));
		await().atMost(DELAI).until(() -> alertes.dernieres().stream()
				.anyMatch(a -> a.getMessage().contains(configuration.groupe("execution"))));
	}

}
