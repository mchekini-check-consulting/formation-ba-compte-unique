package com.example.compteunique.catalogue;

import static com.example.compteunique.catalogue.FichiersCatalogue.fichier;
import static com.example.compteunique.catalogue.FichiersCatalogue.ligne;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.ChargementCatalogue.JourNonOuvre;
import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.catalogue.JournalBatch.Statut;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.CaptureLogs;

// TECH-18 : critères d'acceptation de la chaîne de nuit fiabilisée (relance, rattrapage, contrôles, jours fériés),
// date métier simulée, base en mémoire. Le scénario 7 (deux instances) est vérifié contre PostgreSQL (ChaineDeNuitIT).
class ChaineDeNuitTest {

	/** Lundi 23, mardi 24, mercredi 25/11/2026. */
	private static final LocalDate LUNDI = LocalDate.of(2026, 11, 23);
	private static final LocalDate MARDI = LUNDI.plusDays(1);
	private static final LocalDate MERCREDI = LUNDI.plusDays(2);

	private static final String ORIGINE = "Batch catalogue";

	private final SupportRepository supports = mock(SupportRepository.class);
	private final HistoriqueVlRepository historique = mock(HistoriqueVlRepository.class);
	private final FichierDeposeRepository fichiers = mock(FichierDeposeRepository.class);
	private final JournalBatchRepository journaux = mock(JournalBatchRepository.class);
	private final EvenementCatalogueRepository evenements = mock(EvenementCatalogueRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Evenements kafka = mock(Evenements.class);
	private final AlertesEquipe alertes = mock(AlertesEquipe.class);

	private final List<Support> baseSupports = new ArrayList<>();
	private final List<HistoriqueVl> baseHistorique = new ArrayList<>();
	private final List<FichierDepose> baseFichiers = new ArrayList<>();
	private final List<JournalBatch> baseJournaux = new ArrayList<>();
	private final List<String> alertesEnvoyees = new ArrayList<>();

	private final CalendrierBourse calendrier = CalendriersSimules.avec(LocalDate.of(2026, 12, 25),
			LocalDate.of(2026, 12, 26), LocalDate.of(2027, 1, 1));
	private final ChargementCatalogue chargement = new ChargementCatalogue(supports, historique, fichiers, journaux,
			evenements, dateMetier, kafka, alertes, calendrier, new ReglagesBatch(2, 15, 11, 3, 5));
	private final SimulationBatch simulation = new SimulationBatch();
	private final BatchCatalogue batch = new BatchCatalogue(chargement, dateMetier, simulation);

	@BeforeEach
	void baseEnMemoire() {
		when(supports.save(any())).thenAnswer(appel -> {
			baseSupports.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(supports.findByCodeIsinIn(anyCollection())).thenAnswer(appel -> {
			Collection<String> isins = appel.getArgument(0);
			return baseSupports.stream().filter(s -> isins.contains(s.getCodeIsin())).toList();
		});
		when(historique.save(any())).thenAnswer(appel -> {
			baseHistorique.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(historique.existsBySupportAndDateVl(any(), any())).thenAnswer(appel -> baseHistorique.stream()
				.anyMatch(h -> h.getSupport() == appel.getArgument(0) && h.getDateVl().equals(appel.getArgument(1))));
		when(fichiers.save(any())).thenAnswer(appel -> {
			baseFichiers.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(fichiers.findFirstByDateFichierOrderByIdDesc(any())).thenAnswer(appel -> baseFichiers.reversed().stream()
				.filter(f -> f.getDateFichier().equals(appel.getArgument(0))).findFirst());
		JournauxEnMemoire.brancher(journaux, baseJournaux);
		when(alertes.signaler(anyString(), anyString())).thenAnswer(appel -> {
			alertesEnvoyees.add(appel.getArgument(1));
			return null;
		});
		when(alertes.signalerUneFois(anyString(), anyString())).thenAnswer(appel -> {
			if (alertesEnvoyees.contains(appel.<String>getArgument(1))) {
				return false;
			}
			alertesEnvoyees.add(appel.getArgument(1));
			return true;
		});
	}

	private void heure(LocalDate jour, int heure, int minute) {
		when(dateMetier.maintenant()).thenReturn(jour.atTime(heure, minute).atZone(DateMetier.PARIS));
	}

	/** Le batch vérifie à cette heure (une minute de l'ordonnanceur). */
	private void verifierA(LocalDate jour, int heure, int minute) {
		heure(jour, heure, minute);
		batch.verifier();
	}

	/** Fichier du jour, déposé à la date métier courante ; VL datée du jour, nom propre au jour. */
	private void deposer(LocalDate jour) {
		baseFichiers.add(new FichierDepose("catalogue_uc_" + jour + ".csv", jour,
				fichier(ligne("date_vl=" + jour, "nom=Fonds du " + jour)), OffsetDateTime.now()));
	}

	private List<JournalBatch> journalDu(LocalDate jour) {
		return baseJournaux.stream().filter(j -> j.getDateMetier().equals(jour)).toList();
	}

	private long catalogueMisAJour() {
		return org.mockito.Mockito.mockingDetails(kafka).getInvocations().stream()
				.filter(i -> i.getArguments().length > 1 && "CatalogueMisAJour".equals(i.getArguments()[1])).count();
	}

	@Test
	@DisplayName("Scénario 1 : fichier absent à 2 h, déposé à 8 h → échec et alerte à 2 h, nouvel essai toutes les "
			+ "15 minutes, chargé à 8 h 15, information de reprise, puis la chaîne continue")
	void scenario1FichierDeposeA8h() {
		try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
			for (int minutes = 2 * 60; minutes <= 8 * 60; minutes += 5) {
				verifierA(MARDI, minutes / 60, minutes % 60);
			}
			assertThat(journalDu(MARDI)).hasSize(25) // 2 h, 2 h 15, ..., 8 h
					.allSatisfy(j -> {
						assertThat(j.getStatut()).isEqualTo(Statut.ECHEC);
						assertThat(j.getMotif()).isEqualTo("FICHIER_ABSENT");
						assertThat(j.getDeclenchement()).isEqualTo(Declenchement.AUTOMATIQUE);
					});
			assertThat(journalDu(MARDI).get(1).getDebut().toLocalTime()).hasToString("02:15");

			heure(MARDI, 8, 5);
			deposer(MARDI);
			verifierA(MARDI, 8, 10);
			assertThat(journalDu(MARDI)).hasSize(25);
			verifierA(MARDI, 8, 15);
			verifierA(MARDI, 8, 30);
		}

		assertThat(journalDu(MARDI)).hasSize(26).last().satisfies(j -> {
			assertThat(j.getStatut()).isEqualTo(Statut.TERMINE);
			assertThat(j.getDebut().toLocalTime()).hasToString("08:15");
		});
		assertThat(alertesEnvoyees).containsExactly(
				"Catalogue du 24/11 : fichier absent, nouvel essai toutes les 15 minutes jusqu'à 11 h.",
				"Jours non rattrapés (fichier absent ou illisible) : 17/11, 18/11, 19/11, 20/11, 23/11. Le chargement du "
						+ "jour continue.",
				"Catalogue du 24/11 chargé après un échec : la chaîne de nuit reprend (exécution des ordres, positions).");
		// La chaîne continue : un seul « catalogue mis à jour », pour le jour (exécution des ordres puis positions).
		verify(kafka).enregistrer(eq(Topic.CATALOGUE), eq("CatalogueMisAJour"), eq(MARDI.toString()), any());
		assertThat(catalogueMisAJour()).isEqualTo(1);
		verifierA(MARDI, 11, 0);
		assertThat(alertesEnvoyees).hasSize(3);
	}

	@Test
	@DisplayName("Scénario 1 (logs) : échec avec nouvel essai en warn (motif, date), reprise en info")
	void scenario1Logs() {
		try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
			verifierA(MARDI, 2, 0);
			deposer(MARDI);
			verifierA(MARDI, 2, 15);

			assertThat(logs.lignes()).filteredOn(l -> "catalogue chargé après un échec".equals(l.message()))
					.singleElement().satisfies(l -> {
						assertThat(l.niveau()).isEqualTo("INFO");
						assertThat(l.mdc()).containsEntry("date", "2026-11-24").containsEntry("motif", "REPRISE")
								.containsEntry("layer", "service");
					});
			assertThat(logs.lignes()).filteredOn(l -> "catalogue non rattrapé".equals(l.message()))
					.extracting(l -> l.niveau(), l -> l.mdc().get("motif"))
					.containsOnly(tuple("WARN", "FICHIER_ABSENT"));
		}
	}

	@Test
	@DisplayName("Scénario 2 : fichier toujours absent à 11 h → une alerte finale, plus de tentative automatique ce "
			+ "jour-là, la relance manuelle reste possible")
	void scenario2HeureLimite() {
		try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
			for (int minutes = 2 * 60; minutes <= 14 * 60; minutes += 15) {
				verifierA(MARDI, minutes / 60, minutes % 60);
			}
			assertThat(logs.lignes()).filteredOn(l -> "catalogue non chargé à l'heure limite".equals(l.message()))
					.singleElement().satisfies(l -> {
						assertThat(l.niveau()).isEqualTo("ERROR");
						assertThat(l.mdc()).containsEntry("motif", "HEURE_LIMITE").containsEntry("date", "2026-11-24");
					});
		}

		List<JournalBatch> mardi = journalDu(MARDI);
		assertThat(mardi).filteredOn(j -> j.getDeclenchement() == Declenchement.AUTOMATIQUE).hasSize(36) // 2 h → 10 h 45
				.last().satisfies(j -> assertThat(j.getDebut().toLocalTime()).hasToString("10:45"));
		assertThat(mardi).filteredOn(j -> j.getStatut() == Statut.NON_CHARGE).singleElement().satisfies(j -> {
			assertThat(j.getDeclenchement()).isEqualTo(Declenchement.CONTROLE);
			assertThat(j.getMotif()).isEqualTo("HEURE_LIMITE");
			assertThat(j.getDebut().toLocalTime()).hasToString("11:00");
		});
		assertThat(alertesEnvoyees).containsExactly(
				"Catalogue du 24/11 : fichier absent, nouvel essai toutes les 15 minutes jusqu'à 11 h.",
				"Catalogue du 24/11 non chargé : ordres reportés au prochain jour ouvré, relance manuelle possible.");
		assertThat(catalogueMisAJour()).isZero();

		heure(MARDI, 14, 30);
		deposer(MARDI);
		assertThat(chargement.lancer(Declenchement.MANUEL).getStatut()).isEqualTo(Statut.TERMINE);
		assertThat(alertesEnvoyees).last().asString().startsWith("Catalogue du 24/11 chargé après un échec");
		assertThat(catalogueMisAJour()).isEqualTo(1);
	}

	@Test
	@DisplayName("Scénario 3 : application arrêtée de 1 h à 5 h → chargement dans la minute qui suit le redémarrage, "
			+ "sans alerte « non lancé »")
	void scenario3RedemarrageA5h() {
		deposer(LUNDI);
		deposer(MARDI);
		verifierA(LUNDI, 2, 0);
		alertesEnvoyees.clear();

		verifierA(MARDI, 0, 59); // dernière vérification avant l'arrêt
		verifierA(MARDI, 5, 0); // première après le redémarrage

		assertThat(journalDu(MARDI)).singleElement().satisfies(j -> {
			assertThat(j.getStatut()).isEqualTo(Statut.TERMINE);
			assertThat(j.getDebut().toLocalTime()).hasToString("05:00");
		});
		assertThat(alertesEnvoyees).isEmpty();
	}

	@Test
	@DisplayName("Scénario 4 : application arrêtée tout le mardi, fichiers du mardi et du mercredi présents → mercredi, "
			+ "le mardi est chargé en RATTRAPAGE puis le mercredi ; une seule exécution d'ordres, pour le mercredi")
	void scenario4Rattrapage() {
		deposer(LUNDI);
		verifierA(LUNDI, 2, 0);
		deposer(MARDI);
		deposer(MERCREDI);
		Support support = baseSupports.getFirst();
		alertesEnvoyees.clear();
		org.mockito.Mockito.clearInvocations(kafka);

		try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
			verifierA(MERCREDI, 2, 0);
			assertThat(logs.lignes()).filteredOn(l -> "catalogue rattrapé".equals(l.message())).singleElement()
					.satisfies(l -> {
						assertThat(l.niveau()).isEqualTo("INFO");
						assertThat(l.mdc()).containsEntry("date", "2026-11-24").containsEntry("motif", "RATTRAPAGE");
					});
		}

		assertThat(baseJournaux.stream().filter(j -> !j.getDateMetier().isBefore(MARDI)).toList())
				.extracting(JournalBatch::getDateMetier, JournalBatch::getDeclenchement, JournalBatch::getStatut)
				.containsExactly(tuple(MARDI, Declenchement.RATTRAPAGE, Statut.TERMINE),
						tuple(MERCREDI, Declenchement.AUTOMATIQUE, Statut.TERMINE));
		assertThat(journalDu(MARDI).getFirst().getMotif()).isEqualTo("RATTRAPAGE");
		// Historique complet ; le rattrapage n'a pas modifié le support, le chargement du jour l'a fait.
		assertThat(baseHistorique).extracting(HistoriqueVl::getDateVl).containsExactly(LUNDI, MARDI, MERCREDI);
		assertThat(support.getNom()).isEqualTo("Fonds du " + MERCREDI);
		// Une seule exécution : un seul « catalogue mis à jour », celui du mercredi.
		assertThat(catalogueMisAJour()).isEqualTo(1);
		verify(kafka).enregistrer(eq(Topic.CATALOGUE), eq("CatalogueMisAJour"), eq(MERCREDI.toString()), any());
		assertThat(alertesEnvoyees).isEmpty();
	}

	@Test
	@DisplayName("Rattrapage : un support inconnu est créé, sans événement ; le chargement du jour publie ensuite le "
			+ "retrait d'un support retiré le jour manqué, une seule fois")
	void rattrapageSansEvenement() {
		deposer(LUNDI);
		verifierA(LUNDI, 2, 0);
		baseFichiers.add(new FichierDepose("catalogue_uc_" + MARDI + ".csv", MARDI,
				fichier(ligne("date_vl=" + MARDI, "statut=retire"),
						ligne("code_isin=QZ0000000025", "date_vl=" + MARDI)), OffsetDateTime.now()));
		baseFichiers.add(new FichierDepose("catalogue_uc_" + MERCREDI + ".csv", MERCREDI,
				fichier(ligne("date_vl=" + MERCREDI, "statut=retire"),
						ligne("code_isin=QZ0000000025", "date_vl=" + MERCREDI)), OffsetDateTime.now()));
		org.mockito.Mockito.clearInvocations(kafka);

		verifierA(MERCREDI, 2, 0);

		assertThat(journalDu(MARDI)).singleElement().satisfies(j -> assertThat(j.getAjoutes()).isEqualTo(1));
		assertThat(baseSupports).extracting(Support::getCodeIsin).containsExactly("QZ0000000017", "QZ0000000025");
		verify(kafka).enregistrer(eq(Topic.CATALOGUE), eq("SupportRetire"), eq("QZ0000000017"), any());
		assertThat(org.mockito.Mockito.mockingDetails(kafka).getInvocations()).hasSize(2);
	}

	@Test
	@DisplayName("Rattrapage : fichier d'un jour manqué absent ou illisible → une alerte liste les jours non rattrapés, "
			+ "une seule fois par jour, sans bloquer le chargement du jour")
	void rattrapageFichierAbsent() {
		deposer(LUNDI);
		verifierA(LUNDI, 2, 0);
		baseFichiers.add(new FichierDepose("catalogue_uc_" + MARDI + ".csv", MARDI, "illisible", OffsetDateTime.now()));
		alertesEnvoyees.clear();

		deposer(MERCREDI);
		verifierA(MERCREDI, 2, 0);
		deposer(LUNDI.plusDays(3));
		verifierA(LUNDI.plusDays(3), 2, 0);

		assertThat(journalDu(MARDI)).singleElement().satisfies(j -> {
			assertThat(j.getDeclenchement()).isEqualTo(Declenchement.RATTRAPAGE);
			assertThat(j.getStatut()).isEqualTo(Statut.ECHEC);
			assertThat(j.getMotif()).isEqualTo("FICHIER_ILLISIBLE");
		});
		assertThat(journalDu(MERCREDI)).extracting(JournalBatch::getStatut).containsExactly(Statut.TERMINE);
		assertThat(alertesEnvoyees).containsExactly(
				"Jours non rattrapés (fichier absent ou illisible) : 24/11. Le chargement du jour continue.");
	}

	@Test
	@DisplayName("Rattrapage : 5 jours ouvrés au plus, du plus ancien au plus récent")
	void rattrapageCinqJoursAuPlus() {
		for (int jour = 13; jour <= 25; jour++) {
			LocalDate date = LocalDate.of(2026, 11, jour);
			if (calendrier.estOuvre(date)) {
				deposer(date);
			}
		}
		verifierA(MERCREDI, 2, 0);

		assertThat(baseJournaux).extracting(JournalBatch::getDateMetier, JournalBatch::getDeclenchement)
				.containsExactly(tuple(LocalDate.of(2026, 11, 18), Declenchement.RATTRAPAGE),
						tuple(LocalDate.of(2026, 11, 19), Declenchement.RATTRAPAGE),
						tuple(LocalDate.of(2026, 11, 20), Declenchement.RATTRAPAGE),
						tuple(LUNDI, Declenchement.RATTRAPAGE), tuple(MARDI, Declenchement.RATTRAPAGE),
						tuple(MERCREDI, Declenchement.AUTOMATIQUE));
	}

	@Test
	@DisplayName("Scénario 5 : 3 h, jour ouvré, aucune tentative (batch bloqué) → alerte « batch catalogue non lancé » "
			+ "et log error, une seule fois")
	void scenario5NonLance() {
		simulation.bloquer(true);
		try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
			verifierA(MARDI, 2, 0);
			verifierA(MARDI, 2, 59);
			assertThat(alertesEnvoyees).isEmpty();
			verifierA(MARDI, 3, 0);
			verifierA(MARDI, 3, 1);
			verifierA(MARDI, 6, 0);

			assertThat(logs.lignes()).filteredOn(l -> "batch catalogue non lancé".equals(l.message())).singleElement()
					.satisfies(l -> {
						assertThat(l.niveau()).isEqualTo("ERROR");
						assertThat(l.mdc()).containsEntry("motif", "NON_LANCE").containsEntry("date", "2026-11-24");
					});
		}

		assertThat(alertesEnvoyees)
				.containsExactly("Batch catalogue non lancé le 24/11 : aucune tentative de chargement à 3 h.");
		assertThat(journalDu(MARDI)).singleElement().satisfies(j -> {
			assertThat(j.getStatut()).isEqualTo(Statut.NON_LANCE);
			assertThat(j.getDeclenchement()).isEqualTo(Declenchement.CONTROLE);
		});

		simulation.bloquer(false);
		deposer(MARDI);
		verifierA(MARDI, 6, 1);
		assertThat(chargement.dejaCharge(MARDI)).isTrue();
	}

	@Test
	@DisplayName("Scénario 6 : 25/12 → aucun chargement, aucune alerte ; le lancement manuel est refusé")
	void scenario6Noel() {
		LocalDate noel = LocalDate.of(2026, 12, 25);
		deposer(noel);
		for (int heure = 0; heure < 24; heure++) {
			verifierA(noel, heure, 0);
		}

		assertThat(baseJournaux).isEmpty();
		assertThat(alertesEnvoyees).isEmpty();
		assertThatThrownBy(() -> chargement.lancer(Declenchement.MANUEL)).isInstanceOf(JourNonOuvre.class);
		assertThat(calendrier.joursOuvresPrecedents(LocalDate.of(2026, 12, 28), 2))
				.containsExactly(LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 24));
	}

	@Test
	@DisplayName("Scénario 7 (unitaire) : tentative et contrôles prennent le verrou du batch")
	void scenario7Verrou() {
		deposer(MARDI);
		verifierA(MARDI, 2, 0);

		verify(journaux, org.mockito.Mockito.times(2)).verrouiller(); // la tentative, puis les contrôles
	}

	@Test
	@DisplayName("D3 : redémarrage après 11 h sans aucune tentative → une seule tentative ; en échec, alerte finale "
			+ "directement (pas d'alerte « nouvel essai »)")
	void d3RedemarrageApresLimite() {
		verifierA(MARDI, 12, 0);
		verifierA(MARDI, 12, 15);
		verifierA(MARDI, 13, 0);

		assertThat(journalDu(MARDI)).extracting(JournalBatch::getDeclenchement, JournalBatch::getStatut)
				.containsExactly(tuple(Declenchement.AUTOMATIQUE, Statut.ECHEC),
						tuple(Declenchement.CONTROLE, Statut.NON_CHARGE));
		assertThat(alertesEnvoyees).containsExactly(
				"Catalogue du 24/11 non chargé : ordres reportés au prochain jour ouvré, relance manuelle possible.");
	}

	@Test
	@DisplayName("D3 : redémarrage après 11 h, fichier présent → chargé, la chaîne du jour démarre")
	void d3ChargementTardif() {
		deposer(MARDI);
		verifierA(MARDI, 12, 30);

		assertThat(chargement.dejaCharge(MARDI)).isTrue();
		verify(kafka).enregistrer(eq(Topic.CATALOGUE), eq("CatalogueMisAJour"), eq(MARDI.toString()), any());
	}

	@Test
	@DisplayName("D4 : un chargement manuel réussi arrête les relances automatiques et évite l'alerte finale ; "
			+ "l'information de reprise part quand même")
	void d4ManuelArreteLesRelances() {
		verifierA(MARDI, 2, 0);
		heure(MARDI, 8, 0);
		deposer(MARDI);
		chargement.lancer(Declenchement.MANUEL);
		verifierA(MARDI, 8, 15);
		verifierA(MARDI, 11, 0);

		assertThat(journalDu(MARDI)).extracting(JournalBatch::getDeclenchement, JournalBatch::getStatut)
				.containsExactly(tuple(Declenchement.AUTOMATIQUE, Statut.ECHEC),
						tuple(Declenchement.MANUEL, Statut.TERMINE));
		assertThat(alertesEnvoyees).hasSize(3).last().asString()
				.startsWith("Catalogue du 24/11 chargé après un échec");
	}

	@Test
	@DisplayName("Relance manuelle en échec : comme avant TECH-18, journal en échec et alerte « Batch catalogue en "
			+ "échec »")
	void relanceManuelleEnEchec() {
		heure(MARDI, 9, 0);
		JournalBatch journal = chargement.lancer(Declenchement.MANUEL);

		assertThat(journal.getStatut()).isEqualTo(Statut.ECHEC);
		assertThat(journal.getMotif()).isEqualTo("FICHIER_ABSENT");
		verify(alertes).signaler(ORIGINE, "Batch catalogue en échec : fichier absent");
	}

	@Test
	@DisplayName("Calendrier : en décembre, s'il ne contient aucun jour non ouvré pour l'année suivante, une alerte "
			+ "« Calendrier des jours non ouvrés de AAAA à compléter », une seule fois")
	void calendrierAnneeSuivante() {
		CalendrierBourse sans2028 = CalendriersSimules.avec(LocalDate.of(2027, 1, 1));
		ChargementCatalogue chaine = new ChargementCatalogue(supports, historique, fichiers, journaux, evenements,
				dateMetier, kafka, alertes, sans2028, new ReglagesBatch(2, 15, 11, 3, 5));
		BatchCatalogue batch2027 = new BatchCatalogue(chaine, dateMetier, simulation);

		heure(LocalDate.of(2027, 11, 30), 23, 59);
		batch2027.verifier();
		assertThat(alertesEnvoyees).noneMatch(m -> m.startsWith("Calendrier"));

		heure(LocalDate.of(2027, 12, 1), 0, 0);
		batch2027.verifier();
		heure(LocalDate.of(2027, 12, 1), 0, 1);
		batch2027.verifier();
		heure(LocalDate.of(2027, 12, 2), 3, 0);
		batch2027.verifier();

		verify(alertes, atLeastOnce()).signalerUneFois("Calendrier des jours non ouvrés",
				"Calendrier des jours non ouvrés de 2028 à compléter");
		assertThat(alertesEnvoyees).filteredOn(m -> m.startsWith("Calendrier")).containsExactly(
				"Calendrier des jours non ouvrés de 2028 à compléter");

		// Calendrier 2027 complet au 1er décembre 2026 : rien à signaler.
		alertesEnvoyees.clear();
		heure(LocalDate.of(2026, 12, 1), 0, 0);
		batch.verifier();
		assertThat(alertesEnvoyees).noneMatch(m -> m.startsWith("Calendrier"));
		verify(alertes, never()).signalerUneFois("Calendrier des jours non ouvrés",
				"Calendrier des jours non ouvrés de 2027 à compléter");
	}

	@Test
	@DisplayName("Une erreur des contrôles est journalisée sans arrêter les vérifications suivantes")
	void erreurDesControles() {
		when(journaux.verrouiller()).thenReturn(1).thenThrow(new IllegalStateException());
		deposer(MARDI);

		verifierA(MARDI, 2, 0);

		assertThat(chargement.dejaCharge(MARDI)).isTrue();
	}

	@Test
	@DisplayName("Page de test : simulation « batch catalogue bloqué » lue et changée (journal de recette)")
	void routeSimulationBatch() {
		com.example.compteunique.recette.JournalRecette recette = mock(
				com.example.compteunique.recette.JournalRecette.class);
		CatalogueTestController routes = new CatalogueTestController(chargement, mock(CatalogueService.class),
				new SimulationSupports(), simulation, recette);

		assertThat(routes.simulationBatch().bloque()).isFalse();
		assertThat(routes.simulerBatch(new CatalogueTestController.SimulationBatchVue(true)).bloque()).isTrue();
		assertThat(simulation.estBloque()).isTrue();
		verify(recette).enregistrer("/test/catalogue", "Batch catalogue bloqué", false, true);

		heure(MARDI, 9, 0);
		chargement.lancer(Declenchement.MANUEL);
		assertThat(routes.journal()).singleElement()
				.satisfies(j -> assertThat(j.motif()).isEqualTo("FICHIER_ABSENT"));
	}

	@Test
	@DisplayName("Avant l'heure du batch, ni tentative ni contrôle")
	void avantLHeure() {
		verifierA(MARDI, 1, 59);

		assertThat(baseJournaux).isEmpty();
		assertThat(chargement.aTenter(ZonedDateTime.of(2026, 11, 24, 1, 0, 0, 0, DateMetier.PARIS))).isFalse();
	}

}
