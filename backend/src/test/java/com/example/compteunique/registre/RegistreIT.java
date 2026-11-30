package com.example.compteunique.registre;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.example.compteunique.catalogue.ChargementCatalogue;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.ordres.TypeOrdre;

// CU-378 (TECH-10) : chaîne complète contre un vrai PostgreSQL et un vrai Kafka jetables : catalogue mis à jour → ordres
// exécutés → mouvements → positions calculées. Topics à 3 partitions : l'ordre entre les clés n'est pas garanti.
@SpringBootTest(properties = { "app.test.date-metier-modifiable=true", "app.test.ordres-simules=true",
		"spring.kafka.listener.auto-startup=true", "app.kafka.relais-ms=200",
		"app.catalogue.verification-ms=1000000000", "spring.kafka.consumer.properties.metadata.max.age.ms=1000" })
@Testcontainers
class RegistreIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Container
	@ServiceConnection
	static KafkaContainer kafkaConteneur = new KafkaContainer("apache/kafka:4.1.0");

	private static final Duration DELAI = Duration.ofSeconds(60);
	private static final String UC = "QZ0000000017";
	private static final String UC2 = "QZ0000000025";

	@Autowired
	private OrdresService ordres;
	@Autowired
	private PositionsContrat positions;
	@Autowired
	private ChargementCatalogue catalogue;
	@Autowired
	private DateMetier dateMetier;
	@Autowired
	private Registre registre;
	@Autowired
	private MouvementRegistreRepository mouvements;
	@Autowired
	private JourneeRepository journees;
	@Autowired
	private JournalBackOffice journal;
	@Autowired
	private AlertesEquipe alertes;
	@Autowired
	private Evenements evenements;
	@Autowired
	private ConfigurationKafka configuration;
	@Autowired
	private KafkaOperations<String, String> kafka;
	@Autowired
	private JdbcTemplate sql;

	@BeforeEach
	void topicsEtSupports() throws InterruptedException {
		try (Admin admin = Admin
				.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaConteneur.getBootstrapServers()))) {
			for (Topic topic : Topic.values()) {
				for (String nom : List.of(configuration.nom(topic), configuration.topicErreurs(configuration.nom(topic)))) {
					creer(admin, nom);
				}
			}
		}
		support(UC, "24.75");
		support(UC2, "49.50");
	}

	private static void creer(Admin admin, String nom) throws InterruptedException {
		try {
			admin.createTopics(List.of(new NewTopic(nom, 3, (short) 1))).all().get();
		} catch (ExecutionException e) {
			if (!(e.getCause() instanceof TopicExistsException)) {
				throw new IllegalStateException("Création du topic " + nom + " impossible", e);
			}
		}
	}

	private void support(String isin, String vl) {
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, 'UC', 'A', 'A', 'PER|AV', 4, true, 0.1, 'actif', ?::numeric,"
				+ " date '2026-12-01', 'EUR', 'quotidienne', 'aucun', 'SG', now()) on conflict do nothing", isin, vl);
		vl(isin, "2026-12-01", vl);
	}

	private void vl(String isin, String date, String valeur) {
		sql.update("insert into catalogue.historique_vl (support_id, valeur_liquidative, date_vl, source)"
				+ " select id, ?::numeric, ?::date, 'test' from catalogue.support where code_isin = ?"
				+ " on conflict do nothing", valeur, date, isin);
	}

	private void heure(int jour, int heure) {
		dateMetier.changer(LocalDateTime.of(2026, 12, jour, heure, 0), "Test CU-378");
	}

	private void passer(String contrat, TypeOrdre type, String depart, String arrivee, String montant) {
		ordres.passer(new DemandeOrdre(UUID.randomUUID(), contrat, type, depart, arrivee, new BigDecimal(montant)));
	}

	private void nuit(int jour) {
		heure(jour, 3);
		catalogue.publierMisAJour();
		LocalDate date = LocalDate.of(2026, 12, jour);
		await().atMost(DELAI).until(() -> journees.findById(date).map(Journee::estCalculee).orElse(false));
	}

	@Test
	@DisplayName("Chaîne complète : versements, fonds en euros et arbitrage en deux nuits ; mouvements, positions et "
			+ "instantané identique au recalcul ; « positions calculées » publié une fois par jour")
	void chaineComplete() {
		heure(1, 10);
		positions.enregistrerPositionTest("AV-TEST-IT2", UC, null, new BigDecimal("80"));
		passer("AV-TEST-IT2", TypeOrdre.ARBITRAGE, UC, UC2, "1980");
		passer("PER-TEST-IT2", TypeOrdre.VERSEMENT, null, UC, "990");
		passer("PER-TEST-IT2", TypeOrdre.VERSEMENT, null, FondsEuros.CODE, "300");
		for (int i = 0; i < 12; i++) {
			passer("AV-TEST-N" + i, TypeOrdre.VERSEMENT, null, UC, "49.50");
		}

		nuit(2);
		assertThat(positions.parts("PER-TEST-IT2", UC)).isEqualByComparingTo("40");
		assertThat(positions.encours("PER-TEST-IT2", FondsEuros.CODE)).isEqualByComparingTo("300");
		assertThat(positions.parts("AV-TEST-IT2", UC)).isEqualByComparingTo("0");
		assertThat(registre.mouvements("AV-TEST-IT2")).hasSize(2);

		vl(UC2, "2026-12-02", "49.50");
		nuit(3);
		assertThat(positions.parts("AV-TEST-IT2", UC2)).isEqualByComparingTo("40");
		assertThat(ordres.montantDisponible("AV-TEST-IT2", UC2)).isEqualByComparingTo("1980");
		for (String contrat : registre.contrats()) {
			assertThat(registre.comparer(contrat)).get().satisfies(c -> {
				assertThat(c.identique()).as(contrat).isTrue();
				assertThat(c.recalcul()).isNotEmpty();
			});
		}
		await().atMost(DELAI).until(() -> journal.derniers().stream().map(EvenementRecu::getType)
				.filter("PositionsCalculees"::equals).count() == 2);
		assertThat(journal.derniers()).filteredOn(r -> r.getType().equals("PositionsCalculees"))
				.extracting(EvenementRecu::getCle).containsExactlyInAnyOrder("2026-12-02", "2026-12-03");
	}

	@Test
	@DisplayName("Ajout seul garanti par la base : ni modification ni suppression ; seule la purge de test supprime, puis "
			+ "le droit est refermé")
	void ajoutSeulEtPurge() {
		heure(1, 9);
		positions.enregistrerPositionTest("AV-TEST-PURGE", UC, new BigDecimal("3000"), null);
		UUID id = registre.mouvements("AV-TEST-PURGE").getFirst().getIdentifiant();
		registre.corriger(id, new BigDecimal("5"));
		assertThat(registre.mouvements("AV-TEST-PURGE")).hasSize(3);

		assertThatThrownBy(() -> sql.update("update registre.mouvement set montant = 1")).hasMessageContaining("ajout seul");
		assertThatThrownBy(() -> sql.update("delete from registre.mouvement")).hasMessageContaining("ajout seul");

		positions.viderPositionsDeTest();
		assertThat(registre.mouvements("AV-TEST-PURGE")).isEmpty();
		assertThat(registre.purges().getFirst().getContrats()).contains("AV-TEST-PURGE");
		assertThat(registre.purges().getFirst().getMouvements()).isGreaterThanOrEqualTo(3);
		positions.enregistrerPositionTest("AV-TEST-PURGE", UC, new BigDecimal("10"), null);
		assertThatThrownBy(() -> sql.update("delete from registre.mouvement")).hasMessageContaining("ajout seul");
		assertThat(mouvements.contrats()).contains("AV-TEST-PURGE");
	}

	@Test
	@DisplayName("Message en échec : lu par le groupe registre, il part dans la file .dlt et une alerte est créée")
	void messageEnEchec() {
		kafka.send(configuration.nom(Topic.ORDRES_EXECUTES), "cle-invalide", "illisible");

		await().atMost(DELAI).until(() -> evenements.derniersEnErreur().stream()
				.anyMatch(e -> e.getGroupe().equals(configuration.groupe("registre"))));
		await().atMost(DELAI).until(() -> alertes.dernieres().stream()
				.anyMatch(a -> a.getMessage().contains(configuration.groupe("registre"))));
	}

}
