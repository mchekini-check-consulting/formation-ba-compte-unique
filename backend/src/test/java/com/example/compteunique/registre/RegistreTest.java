package com.example.compteunique.registre;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.evenements.BoiteDEnvoiEnMemoire;
import com.example.compteunique.evenements.EvenementADistribuer;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.ordres.OrdresService.DemandeInvalide;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.registre.MouvementRegistre.Sens;
import com.example.compteunique.registre.MouvementRegistre.Type;
import com.example.compteunique.registre.PositionsTestController.Correction;
import com.example.compteunique.registre.PositionsTestController.RecalculVue;
import com.example.compteunique.registre.Registre.CorrectionImpossible;
import com.example.compteunique.registre.Registre.MouvementIntrouvable;

// CU-378 (TECH-10) : critères d'acceptation du registre, sur des tables en mémoire. L'ajout seul garanti par la base et
// la chaîne complète avec un vrai PostgreSQL et un vrai Kafka : RegistreIT.
class RegistreTest {

	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final LocalDate MERCREDI = LocalDate.of(2026, 12, 2);
	private static final String UC = "QZ0000000017";
	private static final String UC2 = "QZ0000000025";
	private static final String CONTRAT = "AV-TEST-0001";

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final RegistreEnMemoire base = ordres.registreEnMemoire;
	private final Registre registre = ordres.registre;
	private final LectureOrdresExecutes lecture = new LectureOrdresExecutes(registre, ordres.boite.evenements(),
			ordres.boite.configuration());
	private final JournalRecette journal = mock(JournalRecette.class);
	private final PositionsTestController routes = new PositionsTestController(registre, ordres.catalogue, journal);

	@BeforeEach
	void date() {
		ordres.heure(MERCREDI, 3);
		ordres.vl(UC, MARDI, "25.00");
		ordres.vl(UC2, MARDI, "50.00");
	}

	private static String ordreExecute(UUID id, String contrat, String type, String sens, String support, String parts,
			String vl, String montant, LocalDate dateValeur) {
		String uc = parts == null ? "" : ",\"nombreParts\":\"" + parts + "\",\"valeurLiquidative\":\"" + vl + "\"";
		return "{\"id\":\"" + id + "\",\"type\":\"OrdreExecute\",\"cle\":\"" + contrat
				+ "\",\"date\":\"2026-12-02\",\"version\":2,\"contenu\":{\"numeroContrat\":\"" + contrat
				+ "\",\"type\":\"" + type + "\",\"sens\":\"" + sens + "\",\"support\":\"" + support + "\",\"montant\":\""
				+ montant + "\",\"dateValeur\":\"" + dateValeur + "\"" + uc + "}}";
	}

	private static String terminee(LocalDate jour, int ordres) {
		return "{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"ExecutionDuJourTerminee\",\"cle\":\"" + jour
				+ "\",\"date\":\"" + jour + "\",\"version\":2,\"contenu\":{\"ordresExecutes\":" + ordres + "}}";
	}

	private void recevoir(String message) {
		lecture.recevoir(new ConsumerRecord<>("cu-epargne.ordres-executes", 0, 0L, "cle", message));
	}

	private void achat(String contrat, String support, String parts, String vl, String montant) {
		recevoir(ordreExecute(UUID.randomUUID(), contrat, "VERSEMENT", "ACHAT", support, parts, vl, montant, MARDI));
	}

	private void rachat(String support, String parts, String vl, String montant) {
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "RACHAT", "VENTE", support, parts, vl, montant, MERCREDI));
	}

	private List<EvenementADistribuer> evenements(String type) {
		return ordres.boite.deType(type);
	}

	@Test
	@DisplayName("Critère 1 : un « ordre exécuté » lu ajoute un mouvement (contrat, support, sens, parts, VL, montant, date "
			+ "de valeur) et publie « mouvement enregistré » dans le topic des mouvements, clé = contrat")
	void critere1Mouvement() {
		UUID id = UUID.randomUUID();
		recevoir(ordreExecute(id, CONTRAT, "VERSEMENT", "ACHAT", UC, "40.000000", "25.00", "1000.00", MARDI));

		assertThat(base.base).singleElement().satisfies(m -> {
			assertThat(m.getNumeroContrat()).isEqualTo(CONTRAT);
			assertThat(m.getCodeSupport()).isEqualTo(UC);
			assertThat(m.getType()).isEqualTo(Type.VERSEMENT);
			assertThat(m.getSens()).isEqualTo(Sens.ACHAT);
			assertThat(m.getNombreParts()).isEqualByComparingTo("40");
			assertThat(m.getValeurLiquidative()).isEqualByComparingTo("25");
			assertThat(m.getMontant()).isEqualByComparingTo("1000");
			assertThat(m.getDateValeur()).isEqualTo(MARDI);
			assertThat(m.getEvenementOrigine()).isEqualTo(id);
			assertThat(m.getMouvementAnnule()).isNull();
			assertThat(m.getDateMetier()).isEqualTo(MERCREDI);
		});
		assertThat(evenements("MouvementEnregistre")).singleElement().satisfies(e -> {
			assertThat(e.getTopic()).isEqualTo("cu-epargne.mouvements");
			assertThat(e.getCle()).isEqualTo(CONTRAT);
			assertThat(BoiteDEnvoiEnMemoire.contenu(e)).containsEntry("nombreParts", "40.000000")
					.containsEntry("sens", "ACHAT").containsEntry("montant", "1000.00");
		});
	}

	@Test
	@DisplayName("Critère 2 : « ordre exécuté » et « exécution terminée » reçus deux fois : un seul mouvement, un seul "
			+ "instantané ; « ordre rejeté » n'ajoute rien")
	void critere2Idempotence() {
		String message = ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", UC, "40", "25", "1000", MARDI);
		recevoir(message);
		recevoir(message);
		String fin = terminee(MERCREDI, 1);
		recevoir(fin);
		recevoir(fin);
		recevoir(terminee(MERCREDI, 1));
		recevoir(message.replace("OrdreExecute", "OrdreRejete").replaceFirst("\"id\":\"[^\"]*\"",
				"\"id\":\"" + UUID.randomUUID() + "\""));

		assertThat(base.base).hasSize(1);
		assertThat(evenements("MouvementEnregistre")).hasSize(1);
		assertThat(evenements("PositionsCalculees")).hasSize(1);
		assertThat(base.instantanes).hasSize(1);
	}

	@Test
	@DisplayName("Critère 3 : 120 parts à 25,00 € puis 40 parts à 27,50 € : 160 parts au prix moyen de 25,63 € (25,625 en "
			+ "pleine précision) ; une vente ne change pas le prix moyen")
	void critere3PrixMoyen() {
		achat(CONTRAT, UC, "120", "25.00", "3000.00");
		achat(CONTRAT, UC, "40", "27.50", "1100.00");

		var position = registre.positionsDetaillees(CONTRAT).getFirst();
		assertThat(position.nombreParts()).isEqualByComparingTo("160");
		assertThat(position.prixMoyen()).isEqualByComparingTo("25.625");
		assertThat(Arrondi.euros(position.prixMoyen())).isEqualTo(new BigDecimal("25.63"));
		assertThat(routes.contrat(CONTRAT).positions().getFirst().prixMoyen()).isEqualTo(new BigDecimal("25.63"));

		rachat(UC, "60", "30.00", "1800.00");
		position = registre.positionsDetaillees(CONTRAT).getFirst();
		assertThat(position.nombreParts()).isEqualByComparingTo("100");
		assertThat(position.prixMoyen()).isEqualByComparingTo("25.625");
		assertThat(position.montant()).isEqualByComparingTo("2562.50");

		rachat(UC, "100", "30.00", "3000.00");
		assertThat(registre.positions(CONTRAT)).isEmpty();
	}

	@Test
	@DisplayName("PO 30/11 : un mouvement daté après la date métier ne compte ni dans les positions, ni dans l'encours, ni "
			+ "dans le disponible ; il compte dès que sa date de valeur est atteinte")
	void dateDeValeurFuture() {
		LocalDate jeudi = MERCREDI.plusDays(1);
		achat(CONTRAT, UC, "40", "25.00", "1000.00");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", UC, "1800", "25.00", "45000.00", jeudi));
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "500.00",
				jeudi));

		assertThat(registre.positions(CONTRAT)).singleElement()
				.satisfies(p -> assertThat(p.nombreParts()).isEqualByComparingTo("40"));
		assertThat(ordres.positions.encoursParSupport(CONTRAT)).containsOnlyKeys(UC);
		assertThat(ordres.positions.encours(CONTRAT, UC)).isEqualByComparingTo("1000");
		assertThat(ordres.positions.parts(CONTRAT, UC)).isEqualByComparingTo("40");
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("1000");
		// L'instantané du jour suit la même règle ; le mouvement reste visible dans le registre.
		recevoir(terminee(MERCREDI, 3));
		assertThat(base.instantanes).hasSize(1);
		assertThat(routes.contrat(CONTRAT).mouvements()).hasSize(3);

		ordres.heure(jeudi, 0);

		assertThat(ordres.positions.encours(CONTRAT, UC)).isEqualByComparingTo("46000");
		assertThat(ordres.positions.encours(CONTRAT, FondsEuros.CODE)).isEqualByComparingTo("500");
	}

	@Test
	@DisplayName("PO 30/11 : primes nettes et prix moyen ignorent un versement et un rachat datés après la date métier, "
			+ "jusqu'à leur date de valeur")
	void primesNettesDateDeValeurFuture() {
		LocalDate jeudi = MERCREDI.plusDays(1);
		achat(CONTRAT, UC, "40", "25.00", "1000.00");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", UC, "40", "50.00", "2000.00", jeudi));

		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("1000");
		assertThat(registre.positionsDetaillees(CONTRAT).getFirst().prixMoyen()).isEqualByComparingTo("25");

		ordres.heure(jeudi, 3);
		ordres.vl(UC, jeudi, "50.00");
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("3000");
		assertThat(registre.positionsDetaillees(CONTRAT).getFirst().prixMoyen()).isEqualByComparingTo("37.50");

		// Rachat daté du lendemain : sans effet aujourd'hui, au prorata (1 000 € sur 4 000 €) demain.
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "RACHAT", "VENTE", UC, "20", "50.00", "1000.00",
				jeudi.plusDays(1)));
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("3000");
		ordres.heure(jeudi.plusDays(1), 3);
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("2250");
	}

	@Test
	@DisplayName("Critère 4 : une erreur est corrigée par une annulation et un nouveau mouvement ; l'original reste visible "
			+ "et n'est plus compté")
	void critere4Correction() {
		achat(CONTRAT, UC, "40", "25.00", "1000.00");
		MouvementRegistre errone = base.base.getFirst();

		routes.corriger(errone.getIdentifiant(), new Correction(new BigDecimal("30")));

		verify(journal).enregistrer("/test/positions", "Mouvement corrigé, " + CONTRAT + ", " + UC, "40 parts", "30 parts");

		assertThat(base.base).hasSize(3);
		assertThat(base.base.getFirst()).isSameAs(errone);
		assertThat(base.base.get(1)).satisfies(m -> {
			assertThat(m.getType()).isEqualTo(Type.ANNULATION);
			assertThat(m.getMouvementAnnule()).isEqualTo(errone.getIdentifiant());
			assertThat(m.getSens()).isEqualTo(Sens.VENTE);
		});
		assertThat(base.base.get(2).getMontant()).isEqualByComparingTo("750");
		assertThat(registre.positionsDetaillees(CONTRAT).getFirst().nombreParts()).isEqualByComparingTo("30");
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("750");
		assertThat(evenements("MouvementEnregistre")).hasSize(3);
		var vue = routes.contrat(CONTRAT);
		assertThat(vue.mouvements()).hasSize(3);
		assertThat(vue.mouvements().getFirst().annule()).isTrue();

		UUID annule = errone.getIdentifiant();
		UUID annulation = base.base.get(1).getIdentifiant();
		UUID nouveau = base.base.get(2).getIdentifiant();
		assertThatThrownBy(() -> registre.corriger(annule, BigDecimal.ONE)).isInstanceOf(CorrectionImpossible.class);
		assertThatThrownBy(() -> registre.corriger(annulation, BigDecimal.ONE))
				.isInstanceOf(CorrectionImpossible.class);
		for (BigDecimal invalide : new BigDecimal[] { null, BigDecimal.ZERO, new BigDecimal("1.0000001") }) {
			assertThatThrownBy(() -> registre.corriger(nouveau, invalide)).isInstanceOf(CorrectionImpossible.class)
					.hasMessageContaining("quantité positive");
		}
		assertThatThrownBy(() -> registre.corriger(UUID.randomUUID(), BigDecimal.ONE))
				.isInstanceOf(MouvementIntrouvable.class);
		assertThat(routes.introuvable(new MouvementIntrouvable()).getStatusCode().value()).isEqualTo(404);
		assertThat(routes.impossible(new CorrectionImpossible("non")).getStatusCode().value()).isEqualTo(409);
	}

	@Test
	@DisplayName("Critère 5 : les positions recalculées depuis tous les mouvements sont identiques à l'instantané du jour, "
			+ "aussi après une correction ultérieure (signalée)")
	void critere5RecalculIdentique() {
		assertThat(routes.recalculer(CONTRAT).getStatusCode().value()).isEqualTo(409);
		achat(CONTRAT, UC, "0.000204", "9082.68", "1.85");
		achat(CONTRAT, UC, "37.313433", "26.80", "1000.00");
		achat(CONTRAT, UC2, "3", "33.333333", "100.00");
		rachat(UC, "12.5", "26.80", "335.00");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "500.00",
				MARDI));
		recevoir(terminee(MERCREDI, 5));

		RecalculVue comparaison = (RecalculVue) routes.recalculer(" " + CONTRAT + " ").getBody();
		assertThat(comparaison.identique()).isTrue();
		assertThat(comparaison.mouvementsDepuis()).isFalse();
		assertThat(comparaison.dateInstantane()).isEqualTo(MERCREDI);
		assertThat(comparaison.recalcul()).hasSize(3).isEqualTo(comparaison.instantane());
		assertThat(routes.contrat(CONTRAT).instantane().positions()).hasSize(3);

		registre.corriger(base.base.getFirst().getIdentifiant(), BigDecimal.ONE);
		comparaison = (RecalculVue) routes.recalculer(CONTRAT).getBody();
		assertThat(comparaison.identique()).isTrue();
		assertThat(comparaison.mouvementsDepuis()).isTrue();

		base.instantanes.removeFirst();
		assertThat(((RecalculVue) routes.recalculer(CONTRAT).getBody()).identique()).isFalse();
		base.instantanes.add(new InstantanePosition(MERCREDI, CONTRAT,
				new CalculPositions.Position("AUTRE", BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)));
		assertThat(((RecalculVue) routes.recalculer(CONTRAT).getBody()).identique()).isFalse();
	}

	@Test
	@DisplayName("Critère 6 (D5) : 40 000 € versés, contrat valant 50 000 €, rachat de 10 000 € : primes nettes 32 000 €, au "
			+ "prorata, en un ou deux rachats ; un arbitrage ne les change pas")
	void critere6PrimesNettes() {
		achat(CONTRAT, UC, "1000", "25.00", "25000.00");
		achat(CONTRAT, UC2, "300", "50.00", "15000.00");
		ordres.vl(UC, MERCREDI, "32.00");
		ordres.vl(UC2, MERCREDI, "60.00");
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("40000");
		rachat(UC, "156.25", "32.00", "5000.00");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "ARBITRAGE", "VENTE", UC2, "10", "60.00", "600.00", MERCREDI));
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "ARBITRAGE", "ACHAT", UC, "18.75", "32.00", "600.00", MERCREDI));
		rachat(UC, "156.25", "32.00", "5000.00");

		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("32000.00");
		assertThat(routes.contrat(CONTRAT).primesNettes()).isEqualByComparingTo("32000.00");
	}

	private UUID operation(String type, String sens, String support, String parts, String vl, String montant,
			LocalDate dateValeur) {
		UUID id = UUID.randomUUID();
		recevoir(ordreExecute(id, CONTRAT, type, sens, support, parts, vl, montant, dateValeur));
		return id;
	}

	private void verifierSituation(Registre.SituationContrat s, String valeur, String primes) {
		assertThat(s.valeur()).isEqualByComparingTo(valeur);
		assertThat(s.primesNettes()).isEqualByComparingTo(primes);
	}

	@Test
	@DisplayName("CU-340 : argent en transit (UC vendue, achat pas encore fait ou en attente de décision) compté dans la "
			+ "valeur du contrat ; primes nettes justes après un rachat ; positions inchangées")
	void argentEnTransit() {
		achat(CONTRAT, UC, "1000", "25.00", "25000.00");
		achat(CONTRAT, UC2, "300", "50.00", "15000.00");
		ordres.vl(UC, MERCREDI, "30.00");
		ordres.vl(UC2, MERCREDI, "66.666667");
		operation("ARBITRAGE", "VENTE", UC2, "300", "66.666667", "20000.00", MERCREDI);

		verifierSituation(registre.situation(CONTRAT), "50000", "40000");
		assertThat(registre.positions(CONTRAT)).extracting(Registre.PositionContrat::codeSupport).containsExactly(UC);

		UUID rachat = operation("RACHAT", "VENTE", UC, "333.333333", "30.00", "10000.00", MERCREDI);
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("32000.00");
		verifierSituation(registre.situationAvant(CONTRAT, Set.of(rachat), Set.of()).orElseThrow(), "50000", "40000");

		// L'achat arrive : plus rien en transit, rien compté deux fois.
		operation("ARBITRAGE", "ACHAT", UC2, "300", "66.666667", "20000.00", MERCREDI);
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("32000.00");
		assertThat(registre.situation(CONTRAT).valeur().setScale(2, Arrondi.MODE))
				.isEqualByComparingTo("40000.00");
	}

	@Test
	@DisplayName("CU-340 : situation avant un rachat de deux supports : la même dans tous les ordres d'arrivée, aux VL "
			+ "d'exécution, et inchangée par ce qui suit")
	void situationAvantRachat() {
		operation("VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "15000.00", MARDI);
		achat(CONTRAT, UC, "1000", "25.00", "25000.00");
		ordres.vl(UC, MERCREDI, "35.00");
		UUID uc = operation("RACHAT", "VENTE", UC, "200", "35.00", "7000.00", MERCREDI);
		UUID fonds = operation("RACHAT", "VENTE", FondsEuros.CODE, null, null, "3000.00", MERCREDI);
		operation("VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "500.00", MERCREDI);

		verifierSituation(registre.situationAvant(CONTRAT, Set.of(uc, fonds), Set.of()).orElseThrow(), "50000", "40000");
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("32500.00");
		assertThat(registre.situationAvant(CONTRAT, Set.of(UUID.randomUUID()), Set.of())).isEmpty();
	}

	@Test
	@DisplayName("CU-340 : deux rachats du même contrat la même nuit, messages entremêlés : le second est calculé après le "
			+ "premier entier")
	void deuxRachatsLaMemeNuit() {
		operation("VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "15000.00", MARDI);
		achat(CONTRAT, UC, "1000", "25.00", "25000.00");
		ordres.vl(UC, MERCREDI, "35.00");
		UUID fonds1 = operation("RACHAT", "VENTE", FondsEuros.CODE, null, null, "3000.00", MERCREDI);
		UUID fonds2 = operation("RACHAT", "VENTE", FondsEuros.CODE, null, null, "1500.00", MERCREDI);
		UUID uc1 = operation("RACHAT", "VENTE", UC, "200", "35.00", "7000.00", MERCREDI);
		UUID uc2 = operation("RACHAT", "VENTE", UC, "100", "35.00", "3500.00", MERCREDI);

		verifierSituation(registre.situationAvant(CONTRAT, Set.of(fonds1, uc1), Set.of()).orElseThrow(), "50000",
				"40000");
		var second = registre.situationAvant(CONTRAT, Set.of(fonds2, uc2), Set.of(fonds1, uc1)).orElseThrow();
		assertThat(second.valeur()).isEqualByComparingTo("40000");
		assertThat(second.primesNettes()).isCloseTo(new BigDecimal("32000"), within(new BigDecimal("0.000001")));
	}

	@Test
	@DisplayName("Primes nettes : fonds en euros, VL inconnue (dernière VL du registre) et rachat total (0 €)")
	void primesNettesCasParticuliers() {
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "600.00",
				MARDI));
		achat(CONTRAT, "QZ0000000099", "4", "100.00", "400.00");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "RACHAT", "VENTE", FondsEuros.CODE, null, null, "600.00",
				MERCREDI));
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("400.00");
		rachat("QZ0000000099", "4", "90.00", "360.00");
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("0.00");
		rachat("QZ0000000099", "1", "90.00", "90.00");
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("0.00");
	}

	@Test
	@DisplayName("Critère 7 : « exécution du jour terminée » : l'instantané est calculé et « positions calculées » publié, "
			+ "clé = date métier, une seule fois")
	void critere7Instantane() {
		achat(CONTRAT, UC, "40", "25.00", "1000.00");
		achat("PER-TEST-0002", UC, "8", "25.00", "200.00");
		recevoir(terminee(MERCREDI, 2));

		assertThat(base.instantanes).hasSize(2);
		assertThat(evenements("PositionsCalculees")).singleElement().satisfies(e -> {
			assertThat(e.getCle()).isEqualTo("2026-12-02");
			assertThat(e.getTopic()).isEqualTo("cu-epargne.mouvements");
			assertThat(BoiteDEnvoiEnMemoire.contenu(e)).containsEntry("contrats", 2).containsEntry("positions", 2);
		});
		assertThat(base.journees.get(MERCREDI).getMouvementsAttendus()).isEqualTo(2);
	}

	@Test
	@DisplayName("« Exécution terminée » reçue avant les mouvements (autre clé Kafka) : l'instantané attend le dernier "
			+ "mouvement annoncé ; sans ordre exécuté, il est calculé aussitôt")
	void termineeAvantLesMouvements() {
		recevoir(terminee(MERCREDI, 2));
		achat(CONTRAT, UC, "40", "25.00", "1000.00");
		registre.reprendre(CONTRAT, UC, null, BigDecimal.ONE, new BigDecimal("25"));
		assertThat(evenements("PositionsCalculees")).isEmpty();
		achat(CONTRAT, UC2, "2", "50.00", "100.00");
		assertThat(evenements("PositionsCalculees")).hasSize(1);
		assertThat(base.instantanes).hasSize(2);

		recevoir(terminee(LocalDate.of(2026, 12, 3), 0));
		assertThat(evenements("PositionsCalculees")).hasSize(2);
	}

	@Test
	@DisplayName("Message incomplet ou illisible : le traitement échoue (puis file .dlt et alerte)")
	void messageInvalide() {
		String sansSupport = ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", UC, "40", "25", "1000",
				MARDI).replace("\"support\"", "\"autre\"");
		assertThatThrownBy(() -> recevoir(sansSupport)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("support");
		assertThatThrownBy(() -> recevoir("illisible")).hasMessageContaining("illisible");
	}

	@Test
	@DisplayName("« Positions du contrat » lit le registre : encours = parts × VL, montant disponible de TECH-08, parts "
			+ "détenues ; fonds en euros en euros ; un contrat sans mouvement vaut 0")
	void positionsDuContrat() {
		achat(CONTRAT, UC, "120", "25.00", "3000.00");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "500.00",
				MARDI));
		ordres.passer(CONTRAT, TypeOrdre.RACHAT, UC, null, "1000");

		assertThat(ordres.positions.encours(CONTRAT, UC)).isEqualByComparingTo("3000");
		assertThat(ordres.positions.encours(CONTRAT, FondsEuros.CODE)).isEqualByComparingTo("500");
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("2000");
		assertThat(ordres.positions.parts(CONTRAT, UC)).isEqualByComparingTo("120");
		assertThat(ordres.positions.parts(CONTRAT, FondsEuros.CODE)).isEqualByComparingTo("0");
		assertThat(ordres.positions.encours("AUTRE", UC)).isEqualByComparingTo("0");
		when(ordres.catalogue.support(UC)).thenReturn(java.util.Optional.empty());
		assertThat(ordres.positions.encours(CONTRAT, UC)).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("Positions de test : mouvement « reprise de test » ; 3 000 € à 9 082,68 € donnent 3 000,00 € disponibles "
			+ "(critère TECH-08) ; sans VL connue, refus clair ; jamais lues hors dev et qualif")
	void positionsDeTest() {
		ordres.vl(UC2, MERCREDI, "9082.68");
		ordres.positions.enregistrerPositionTest(CONTRAT, UC2, new BigDecimal("3000"), null);
		ordres.positions.enregistrerPositionTest(CONTRAT, UC, null, new BigDecimal("4"));
		ordres.positions.enregistrerPositionTest(CONTRAT, FondsEuros.CODE, new BigDecimal("500"), null);

		assertThat(base.base).extracting(MouvementRegistre::getType).containsOnly(Type.REPRISE_TEST);
		assertThat(ordres.service.montantDisponible(CONTRAT, UC2)).isEqualByComparingTo("3000.00");
		assertThat(ordres.positions.encours(CONTRAT, UC)).isEqualByComparingTo("100");
		assertThat(ordres.positions.positionsDeTest()).hasSize(3).first().satisfies(r -> {
			assertThat(r.codeIsin()).isEqualTo(FondsEuros.CODE);
			assertThat(r.nombreParts()).isNull();
		});
		assertThat(registre.primesNettes(CONTRAT)).isEqualByComparingTo("3600");
		assertThatThrownBy(() -> ordres.positions.enregistrerPositionTest(CONTRAT, "QZ0000000099", BigDecimal.TEN, null))
				.isInstanceOf(DemandeInvalide.class).hasMessageContaining("Aucune valeur liquidative connue");
		assertThat(base.registre(false).positions(CONTRAT)).isEmpty();
	}

	@Test
	@DisplayName("D10 : la purge supprime tous les mouvements des contrats de test qui ont une reprise ; sur un contrat "
			+ "souscrit, les reprises seulement ; les autres contrats restent ; la purge est journalisée")
	void purge() {
		ordres.positions.viderPositionsDeTest();
		assertThat(base.purges).isEmpty();
		ordres.positions.enregistrerPositionTest(CONTRAT, UC, new BigDecimal("3000"), null);
		achat(CONTRAT, UC, "40", "25.00", "1000.00");
		ordres.positions.enregistrerPositionTest("AV-SOUSCRIT", UC, new BigDecimal("100"), null);
		achat("AV-SOUSCRIT", UC, "4", "25.00", "100.00");
		achat("AV-AUTRE", UC, "8", "25.00", "200.00");
		recevoir(terminee(MERCREDI, 3));
		when(ordres.contratsSouscrits.estSouscrit("AV-SOUSCRIT")).thenReturn(true);

		ordres.positions.viderPositionsDeTest();

		assertThat(base.base).extracting(MouvementRegistre::getNumeroContrat).containsExactly("AV-SOUSCRIT", "AV-AUTRE");
		assertThat(base.instantanes).extracting(InstantanePosition::getNumeroContrat).containsExactly("AV-AUTRE");
		assertThat(routes.accueil().contrats()).containsExactly("AV-AUTRE", "AV-SOUSCRIT");
		assertThat(routes.accueil().purges()).singleElement().satisfies(p -> {
			assertThat(p.contrats()).isEqualTo(CONTRAT + ", AV-SOUSCRIT (reprises seulement)");
			assertThat(p.mouvements()).isEqualTo(3);
			assertThat(p.purgeLe()).isNotNull();
		});
	}

	@Test
	@DisplayName("Page de test : contrat sans mouvement ni instantané ; fonds en euros corrigé en euros ; absente en preprod "
			+ "et prod (REGISTRE_SIMULE=false)")
	void pageDeTest() {
		var vide = routes.contrat("INCONNU");
		assertThat(vide.positions()).isEmpty();
		assertThat(vide.instantane()).isNull();
		assertThat(vide.primesNettes()).isEqualByComparingTo("0");
		recevoir(ordreExecute(UUID.randomUUID(), CONTRAT, "VERSEMENT", "ACHAT", FondsEuros.CODE, null, null, "500.00",
				MARDI));
		var corrige = routes.corriger(base.base.getFirst().getIdentifiant(), new Correction(new BigDecimal("450.50")));
		verify(journal).enregistrer("/test/positions", "Mouvement corrigé, " + CONTRAT + ", " + FondsEuros.CODE, "500.00 €",
				"450.50 €");
		assertThat(corrige.positions()).singleElement().satisfies(p -> {
			assertThat(p.valorisation()).isEqualByComparingTo("450.50");
			assertThat(p.nombreParts()).isNull();
		});
		ConditionalOnProperty condition = PositionsTestController.class.getAnnotation(ConditionalOnProperty.class);
		assertThat(condition.name()).containsExactly("app.test.registre-simule");
		assertThat(condition.havingValue()).isEqualTo("true");
	}


	@Test
	@DisplayName("CU-538 : la photo des positions garde le prix moyen en pleine précision (25,625, pas 25,63) et la somme "
			+ "investie exacte (4 100,00 €) ; seul l'affichage arrondit au centime")
	void cu538InstantanePleinePrecision() {
		achat(CONTRAT, UC, "120", "25.00", "3000.00");
		achat(CONTRAT, UC, "40", "27.50", "1100.00");
		recevoir(terminee(MERCREDI, 2));

		assertThat(base.instantanes).singleElement().satisfies(i -> {
			assertThat(i.position().prixMoyen()).isEqualByComparingTo("25.625");
			assertThat(i.position().prixMoyen().scale()).isGreaterThanOrEqualTo(6);
			assertThat(i.position().montant()).isEqualByComparingTo("4100.00");
		});
		assertThat(routes.contrat(CONTRAT).instantane().positions()).singleElement().satisfies(p -> {
			assertThat(p.prixMoyen()).isEqualTo(new BigDecimal("25.63"));
			assertThat(p.montantInvesti()).isEqualTo(new BigDecimal("4100.00"));
		});
	}
}
