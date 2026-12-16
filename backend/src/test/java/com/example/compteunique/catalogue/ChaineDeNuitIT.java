package com.example.compteunique.catalogue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.alertes.Alerte;
import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.catalogue.JournalBatch.Statut;
import com.example.compteunique.datemetier.DateMetier;

// TECH-18 contre un vrai PostgreSQL : la migration V63 (motif du journal, calendrier initial 2026 à 2028) correspond aux
// entités (ddl-auto: validate), et deux instances qui vérifient en même temps (scénario 7, préproduction et production)
// ne font qu'une tentative par créneau, un seul chargement et une seule alerte, grâce au verrou du batch.
// Batch automatique désactivé pendant le test (vérification toutes les 1 000 000 s) : les « instances » sont des fils.
@SpringBootTest(properties = { "app.test.date-metier-modifiable=true", "app.catalogue.verification-ms=1000000000" })
@Testcontainers
class ChaineDeNuitIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ChargementCatalogue chargement;
	@Autowired
	private CalendrierBourse calendrier;
	@Autowired
	private DateMetier dateMetier;
	@Autowired
	private AlertesEquipe alertes;
	@Autowired
	private JdbcTemplate sql;

	@AfterEach
	void dateReelle() {
		dateMetier.revenirALaDateReelle("Test TECH-18");
	}

	private void heure(LocalDate jour, int heure, int minute) {
		dateMetier.changer(jour.atTime(heure, minute), "Test TECH-18");
	}

	/** Deux instances vérifient en même temps : tentative si besoin, puis contrôles (comme BatchCatalogue). */
	private void deuxInstances() throws Exception {
		ExecutorService instances = Executors.newFixedThreadPool(2);
		CountDownLatch depart = new CountDownLatch(1);
		try {
			List<Future<?>> fins = new ArrayList<>();
			for (int i = 0; i < 2; i++) {
				fins.add(instances.submit(() -> {
					depart.await();
					if (chargement.aTenter(dateMetier.maintenant())) {
						chargement.lancer(Declenchement.AUTOMATIQUE);
					}
					chargement.controler();
					return null;
				}));
			}
			depart.countDown();
			for (Future<?> fin : fins) {
				fin.get(60, TimeUnit.SECONDS);
			}
		} finally {
			instances.shutdownNow();
		}
	}

	private long alertesContenant(String texte) {
		return alertes.dernieres().stream().map(Alerte::getMessage).filter(m -> m.contains(texte)).count();
	}

	private List<JournalBatch> journalDu(LocalDate jour) {
		return chargement.journal().stream().filter(j -> j.getDateMetier().equals(jour)).toList();
	}

	@Test
	@DisplayName("Migration V63 : calendrier initial (fermetures de la Bourse de Paris 2026 à 2028) utilisé tout de suite")
	void calendrierInitial() {
		assertThat(calendrier.joursNonOuvres()).hasSize(18).extracting(CalendrierBourse.JourNonOuvreVue::jour)
				.contains(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 3, 26), LocalDate.of(2028, 4, 17));
		assertThat(calendrier.estOuvre(LocalDate.of(2026, 12, 25))).isFalse();
		assertThat(calendrier.estOuvre(LocalDate.of(2026, 12, 24))).isTrue();
		assertThat(calendrier.anneeVide(2028)).isFalse();
		assertThat(calendrier.anneeVide(2029)).isTrue();

		calendrier.ajouter(LocalDate.of(2029, 1, 1), "Jour de l'an");
		assertThat(calendrier.estOuvre(LocalDate.of(2029, 1, 1))).isFalse();
		assertThat(calendrier.retirer(LocalDate.of(2029, 1, 1))).isTrue();
		assertThat(calendrier.estOuvre(LocalDate.of(2029, 1, 1))).isTrue();
	}

	@Test
	@DisplayName("Scénario 7 : deux instances, fichier absent → une seule tentative par créneau et une seule alerte ; "
			+ "puis fichier déposé → un seul chargement, un seul « catalogue mis à jour »")
	void deuxInstancesUnSeulChargement() throws Exception {
		LocalDate jour = LocalDate.of(2027, 2, 2);

		heure(jour, 2, 0);
		deuxInstances();
		heure(jour, 2, 15);
		deuxInstances();

		assertThat(journalDu(jour)).extracting(JournalBatch::getStatut, JournalBatch::getMotif)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(Statut.ECHEC, "FICHIER_ABSENT"),
						org.assertj.core.groups.Tuple.tuple(Statut.ECHEC, "FICHIER_ABSENT"));
		assertThat(alertesContenant("Catalogue du 02/02 : fichier absent")).isEqualTo(1);

		chargement.deposer("catalogue_uc_2027-02-02.csv", FichiersCatalogue.principal().replace("2026-11-20",
				"2027-02-02"));
		heure(jour, 2, 30);
		deuxInstances();
		heure(jour, 2, 45);
		deuxInstances();

		assertThat(journalDu(jour)).filteredOn(j -> j.getStatut() == Statut.TERMINE).hasSize(1);
		assertThat(sql.queryForObject("select count(*) from catalogue.evenement where date_metier = ?", Long.class,
				jour)).isEqualTo(1);
		assertThat(sql.queryForObject("select count(*) from evenements.a_distribuer where type = 'CatalogueMisAJour'"
				+ " and cle = ?", Long.class, jour.toString())).isEqualTo(1);
		assertThat(alertesContenant("Catalogue du 02/02 chargé après un échec")).isEqualTo(1);
		assertThat(alertesContenant("Jours non rattrapés")).isEqualTo(1);
	}

	@Test
	@DisplayName("Scénario 7 : deux instances à l'heure limite et à l'heure de contrôle → une seule alerte de chaque")
	void deuxInstancesUneSeuleAlerte() throws Exception {
		LocalDate jour = LocalDate.of(2027, 2, 3);

		heure(jour, 10, 50);
		deuxInstances();
		heure(jour, 11, 0);
		deuxInstances();

		assertThat(journalDu(jour)).filteredOn(j -> j.getStatut() == Statut.NON_CHARGE).hasSize(1);
		assertThat(alertesContenant("Catalogue du 03/02 non chargé")).isEqualTo(1);

		LocalDate lendemain = LocalDate.of(2027, 2, 4);
		heure(lendemain, 3, 0);
		ExecutorService instances = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch depart = new CountDownLatch(1);
			List<Future<?>> fins = new ArrayList<>();
			for (int i = 0; i < 2; i++) {
				fins.add(instances.submit(() -> {
					depart.await();
					chargement.controler(); // batch bloqué : seuls les contrôles tournent
					return null;
				}));
			}
			depart.countDown();
			for (Future<?> fin : fins) {
				fin.get(60, TimeUnit.SECONDS);
			}
		} finally {
			instances.shutdownNow();
		}

		assertThat(journalDu(lendemain)).singleElement().satisfies(j -> {
			assertThat(j.getStatut()).isEqualTo(Statut.NON_LANCE);
			assertThat(j.getDeclenchement()).isEqualTo(Declenchement.CONTROLE);
		});
		assertThat(alertesContenant("Batch catalogue non lancé le 04/02")).isEqualTo(1);
	}

	@Test
	@DisplayName("Scénario 6 : 25/12 → aucune tentative ni contrôle")
	void noel() throws Exception {
		LocalDate noel = LocalDate.of(2026, 12, 25);
		heure(noel, 3, 0);
		deuxInstances();
		heure(noel, 11, 0);
		deuxInstances();

		assertThat(journalDu(noel)).isEmpty();
		assertThat(alertesContenant("25/12")).isZero();
	}

}
