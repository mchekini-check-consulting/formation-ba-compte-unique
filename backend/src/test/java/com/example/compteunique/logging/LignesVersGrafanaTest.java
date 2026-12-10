package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CU-543 scénario 6 (PO 10/12/2026), sur la vraie configuration des logs (logback-spring.xml), au niveau debug comme
 * en dev : aucune ligne qui part vers Grafana (champ layer) ne contient d'IBAN, de nom, de prénoms, de date de
 * naissance ni de solde. Les lignes des bibliothèques (Hibernate, Spring, Kafka...) écrites pendant une action n'y
 * vont jamais, et Hibernate n'écrit plus le contenu des fiches.
 */
class LignesVersGrafanaTest {

	/** Ce qui ne doit jamais partir vers Grafana : IBAN, nom, prénoms, date de naissance, solde. */
	private static final List<Pattern> DONNEES_PERSONNELLES = List.of(
			Pattern.compile("\\b[A-Z]{2}\\d{2}[A-Z0-9 ]{11,30}\\b"),
			Pattern.compile("(?i)\\biban\\b"),
			Pattern.compile("(?i)\\bnom(Naissance|Usage)?\\s*[=:]"),
			Pattern.compile("(?i)\\bpr[ée]noms?\\s*[=:]"),
			Pattern.compile("(?i)naissance\\s*[=:]"),
			Pattern.compile("(?i)\\bsolde(Centimes)?\\s*[=:]"));

	private static final String FICHE_COMPTE = "Compte{id=7, iban=FR7630006000011234567890189, soldeCentimes=424050}";
	private static final String FICHE_DOSSIER = "Dossier{nomNaissance=Martin, prenoms=Claire Anne, "
			+ "dateNaissance=1984-03-12, communeNaissance=Lyon}";

	private final JsonMapper json = JsonMapper.builder().build();
	private final ByteArrayOutputStream sortie = new ByteArrayOutputStream();
	private PrintStream sortieOrigine;
	private LoggerContext contexte;

	@BeforeEach
	void configurerCommeEnDev() throws Exception {
		sortieOrigine = System.out;
		System.setOut(new PrintStream(sortie, true, StandardCharsets.UTF_8));
		contexte = new LoggerContext();
		contexte.setMDCAdapter(new LogbackMDCAdapter());
		JoranConfigurator configuration = new JoranConfigurator();
		configuration.setContext(contexte);
		URL fichier = getClass().getResource("/logback-spring.xml");
		configuration.doConfigure(fichier);
		contexte.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).setLevel(Level.DEBUG); // LOG_LEVEL=debug (dev)
	}

	@AfterEach
	void restaurer() {
		contexte.stop();
		System.setOut(sortieOrigine);
	}

	/** Une action en cours (layer posé) pendant laquelle les bibliothèques écrivent le contenu des fiches. */
	private void actionAvecLignesDeBibliotheques() {
		contexte.getMDCAdapter().put("layer", "service");
		contexte.getMDCAdapter().put("requestId", "demande-42");
		Logger hibernate = contexte.getLogger("org.hibernate.orm.core");
		hibernate.debug("Listing entities:");
		hibernate.debug(FICHE_COMPTE);
		hibernate.debug(FICHE_DOSSIER);
		contexte.getLogger("org.hibernate.SQL").debug("select c1_0.iban from compte c1_0 where c1_0.id=?");
		contexte.getLogger("org.springframework.orm.jpa.JpaTransactionManager").debug("Committing " + FICHE_COMPTE);
		contexte.getLogger("org.apache.kafka.clients.producer.KafkaProducer").debug("Sending " + FICHE_DOSSIER);
		contexte.getLogger("com.example.compteunique.versement.VersementsLibres").info("versement signé");
		contexte.getMDCAdapter().clear();
	}

	private List<JsonNode> lignes() {
		return sortie.toString(StandardCharsets.UTF_8).lines().map(json::readTree).toList();
	}

	private List<JsonNode> lignesVersGrafana() {
		return lignes().stream().filter(ligne -> ligne.has("layer")).toList();
	}

	@Test
	@DisplayName("Scénario 6 : aucune ligne envoyée vers Grafana ne contient d'IBAN, de nom, de prénoms, de naissance ni de solde")
	void aucuneDonneePersonnelleVersGrafana() {
		actionAvecLignesDeBibliotheques();

		assertThat(lignesVersGrafana()).isNotEmpty().allSatisfy(ligne -> assertThat(DONNEES_PERSONNELLES)
				.noneMatch(motif -> motif.matcher(ligne.toString()).find()));
	}

	@Test
	@DisplayName("Seules nos lignes portent le champ layer ; celles des bibliothèques restent sur le serveur, sans layer")
	void seulesNosLignesVontVersGrafana() {
		actionAvecLignesDeBibliotheques();

		assertThat(lignesVersGrafana()).singleElement().satisfies(ligne -> {
			assertThat(ligne.get("msg").asString()).isEqualTo("versement signé");
			assertThat(ligne.get("logger_name").asString()).startsWith(FiltreApplication.PAQUET_APPLICATION);
			assertThat(ligne.get("layer").asString()).isEqualTo("service");
		});
		assertThat(lignes()).filteredOn(ligne -> !ligne.has("layer")).isNotEmpty()
				.allSatisfy(ligne -> assertThat(ligne.get("logger_name").asString())
						.doesNotStartWith(FiltreApplication.PAQUET_APPLICATION)
						.satisfies(nom -> assertThat(ligne.get("requestId").asString()).isEqualTo("demande-42")));
	}

	@Test
	@DisplayName("Hibernate n'écrit plus le contenu des fiches ni les requêtes, même en debug")
	void hibernateSansContenuDesFiches() {
		actionAvecLignesDeBibliotheques();

		assertThat(lignes()).noneMatch(ligne -> ligne.get("logger_name").asString().startsWith("org.hibernate"));
		assertThat(sortie.toString(StandardCharsets.UTF_8)).doesNotContain("Listing entities", "c1_0.iban");
	}

	@Test
	@DisplayName("Le test détecte bien une donnée personnelle (garde-fou du scénario 6)")
	void detecteUneDonneePersonnelle() {
		for (String ligne : List.of(FICHE_COMPTE, FICHE_DOSSIER, "IBAN FR76 3000 6000 0112 3456 7890 189")) {
			assertThat(DONNEES_PERSONNELLES).anyMatch(motif -> motif.matcher(ligne).find());
		}
		for (String ligne : List.of("versement signé", "{\"cliente\":\"e6aaec50-e3ed-4e91-91f0-a3ed6435407a\","
				+ "\"contrat\":\"PER-TEST-50C39D40\",\"montant\":\"100.00\",\"date\":\"2026-12-09\"}")) {
			assertThat(DONNEES_PERSONNELLES).noneMatch(motif -> motif.matcher(ligne).find());
		}
	}

}
