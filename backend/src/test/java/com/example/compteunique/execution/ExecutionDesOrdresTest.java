package com.example.compteunique.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.evenements.BoiteDEnvoiEnMemoire;
import com.example.compteunique.evenements.EvenementADistribuer;
import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;
import com.example.compteunique.execution.BouchonSocieteDeGestion.Scenario;
import com.example.compteunique.execution.OrdreNet.ReponseNet;
import com.example.compteunique.execution.OrdreNonExecute.Resultat;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.ordres.OrdresService.AnnulationImpossible;
import com.example.compteunique.ordres.OrdresService.DemandeInvalide;
import com.example.compteunique.ordres.StatutOrdre;
import com.example.compteunique.ordres.TypeOrdre;

// CU-377 (TECH-09) : critères d'acceptation de l'exécution, avec le vrai module Ordres et la vraie boîte d'envoi sur une
// base en mémoire. La même chaîne avec un vrai PostgreSQL et un vrai Kafka : ExecutionIT.
class ExecutionDesOrdresTest {

	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final LocalDate MERCREDI = LocalDate.of(2026, 12, 2);
	private static final LocalDate JEUDI = LocalDate.of(2026, 12, 3);
	private static final LocalDate VENDREDI = LocalDate.of(2026, 12, 4);
	private static final String UC = "QZ0000000017";
	private static final String UC2 = "QZ0000000025";
	private static final String CONTRAT = "AV-TEST-0001";

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final DepotsExecution base = new DepotsExecution();
	private final AlertesEquipe alertes = mock(AlertesEquipe.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final BouchonSocieteDeGestion societe = new BouchonSocieteDeGestion(base.scenarios, ordres.dateMetier, true);
	private final ExecutionDesOrdres execution = new ExecutionDesOrdres(ordres.suivi, ordres.catalogue,
			ordres.positions, societe, gestion, ordres.decimales, ordres.dateMetier, ordres.boite.evenements(), alertes,
			base.jours, base.nets, base.executions, base.nonExecutes, base.enAttente);
	private final DemarrageExecution demarrage = new DemarrageExecution(execution, ordres.boite.evenements(),
			ordres.boite.configuration(), ordres.dateMetier, base.jours, alertes, true);

	@BeforeEach
	void mardiMatin() {
		ordres.heure(MARDI, 10);
		ordres.vl(UC, LocalDate.of(2026, 11, 30), "25.00");
		ordres.vl(UC2, LocalDate.of(2026, 11, 30), "50.00");
		when(gestion.produit(anyString())).thenReturn(Optional.empty());
	}

	private static String catalogueMisAJour(UUID id, LocalDate date) {
		return "{\"id\":\"" + id + "\",\"type\":\"CatalogueMisAJour\",\"cle\":\"" + date + "\",\"date\":\"" + date
				+ "\",\"version\":2,\"contenu\":{}}";
	}

	private void recevoir(String message) {
		demarrage.recevoir(new ConsumerRecord<>("cu-epargne.catalogue", 0, 0L, "cle", message));
	}

	/** La nuit suivante à 2 h : « catalogue mis à jour » pour ce jour. */
	private void nuit(LocalDate jour) {
		ordres.heure(jour, 2);
		recevoir(catalogueMisAJour(UUID.randomUUID(), jour));
	}

	private List<EvenementADistribuer> evenements(String type) {
		return ordres.boite.deType(type);
	}

	private void position(String support, String parts) {
		ordres.positions.enregistrerPositionTest(CONTRAT, support, null, new BigDecimal(parts));
	}

	private Ordre versement(String contrat, String montant) {
		return ordres.passer(contrat, TypeOrdre.VERSEMENT, null, UC, montant);
	}

	@Test
	@DisplayName("Critère 1 : étant donné « catalogue mis à jour » pour la date métier du jour, quand il est lu, alors "
			+ "l'exécution des ordres du jour démarre")
	void critere1Demarrage() {
		Ordre ordre = versement(CONTRAT, "1000");
		ordres.vl(UC, MARDI, "25.00");

		nuit(MERCREDI);

		assertThat(base.baseJours).containsOnlyKeys(MERCREDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
	}

	@Test
	@DisplayName("Critère 2 : « catalogue mis à jour » reçu une seconde fois pour la même date (même message, ou nouveau "
			+ "message) : aucun ordre n'est exécuté une deuxième fois")
	void critere2Idempotence() {
		versement(CONTRAT, "1000");
		ordres.vl(UC, MARDI, "25.00");
		ordres.heure(MERCREDI, 2);
		UUID id = UUID.randomUUID();

		recevoir(catalogueMisAJour(id, MERCREDI));
		recevoir(catalogueMisAJour(id, MERCREDI));
		recevoir(catalogueMisAJour(UUID.randomUUID(), MERCREDI));

		assertThat(base.baseExecutions).hasSize(1);
		assertThat(evenements("OrdreExecute")).hasSize(1);
		assertThat(evenements("ExecutionDuJourTerminee")).hasSize(1);
	}

	@Test
	@DisplayName("Premier démarrage : un ancien « catalogue mis à jour », d'une autre date, est ignoré ; « support "
			+ "retiré » ne démarre rien")
	void autresEvenementsIgnores() {
		Ordre ordre = versement(CONTRAT, "1000");
		ordres.vl(UC, MARDI, "25.00");
		ordres.heure(MERCREDI, 2);

		recevoir(catalogueMisAJour(UUID.randomUUID(), LocalDate.of(2026, 11, 26)));
		recevoir(catalogueMisAJour(UUID.randomUUID(), LocalDate.of(2026, 12, 31)));
		recevoir(catalogueMisAJour(UUID.randomUUID(), MERCREDI).replace("CatalogueMisAJour", "SupportRetire"));

		assertThat(base.baseJours).isEmpty();
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.DEMANDE);
	}

	@Test
	@DisplayName("Critère 3 : batch en échec (fichier absent) : sans « catalogue mis à jour » rien n'est exécuté ; sans VL "
			+ "du jour l'ordre reste « en cours », puis il est exécuté après le prochain « catalogue mis à jour »")
	void critere3FichierAbsent() {
		Ordre ordre = versement(CONTRAT, "1000");

		nuit(MERCREDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
		assertThat(base.baseNonExecutes).singleElement().satisfies(n -> {
			assertThat(n.getResultat()).isEqualTo(Resultat.EN_COURS);
			assertThat(n.getMotif()).isEqualTo(ExecutionDesOrdres.VL_ABSENTE);
			assertThat(n.getOrdreId()).isEqualTo(ordre.getId());
		});
		assertThat(base.baseExecutions).isEmpty();

		ordres.vl(UC, MERCREDI, "20.00");
		nuit(JEUDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(ordre.getPartsReelles()).isEqualByComparingTo("50");
	}

	@Test
	@DisplayName("Critère 4 : trois achats pour 5 000 € et une vente de 2 000 € sur un support : un seul ordre net "
			+ "d'achat de 3 000 € est transmis à la société de gestion")
	void critere4Compensation() {
		ordres.positions.enregistrerPositionTest("AV-TEST-0004", UC, null, new BigDecimal("80"));
		versement("AV-TEST-0001", "2000");
		versement("AV-TEST-0002", "1500");
		versement("AV-TEST-0003", "1500");
		ordres.passer("AV-TEST-0004", TypeOrdre.RACHAT, UC, null, "2000");
		ordres.vl(UC, MARDI, "25.00");

		nuit(MERCREDI);

		assertThat(base.baseNets).singleElement().satisfies(net -> {
			assertThat(net.getSens()).isEqualTo(Sens.ACHAT);
			assertThat(net.getMontant()).isEqualByComparingTo("3000");
			assertThat(net.getReponse()).isEqualTo(ReponseNet.ACCEPTE);
			assertThat(net.getCodeSupport()).isEqualTo(UC);
		});
		assertThat(base.baseExecutions).hasSize(4);
	}

	@Test
	@DisplayName("Compensation : achats et ventes égaux, rien n'est transmis et les ordres sont exécutés ; ventes "
			+ "supérieures, un net de vente")
	void netNulOuVente() {
		position(UC, "200");
		versement("AV-TEST-0002", "1000");
		ordres.passer(CONTRAT, TypeOrdre.RACHAT, UC, null, "1000");
		ordres.vl(UC, MARDI, "25.00");
		nuit(MERCREDI);
		assertThat(base.baseNets).singleElement()
				.satisfies(net -> assertThat(net.getReponse()).isEqualTo(ReponseNet.NON_TRANSMIS));
		assertThat(base.baseExecutions).hasSize(2);

		ordres.passer(CONTRAT, TypeOrdre.RACHAT, UC, null, "500");
		ordres.vl(UC, MERCREDI, "25.00");
		nuit(JEUDI);
		assertThat(base.baseNets.getLast().getSens()).isEqualTo(Sens.VENTE);
		assertThat(base.baseNets.getLast().getMontant()).isEqualByComparingTo("500");
	}

	@Test
	@DisplayName("Critère 5 : achat de 1 000 € à 25,00 € : 40 parts, ordre « exécuté », événement « ordre exécuté » avec "
			+ "le numéro de contrat comme clé")
	void critere5QuaranteParts() {
		Ordre ordre = versement(CONTRAT, "1000");
		ordres.vl(UC, MARDI, "25.00");

		nuit(MERCREDI);

		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(ordre.getPartsReelles()).isEqualByComparingTo("40");
		assertThat(ordre.getMontantReel()).isEqualByComparingTo("1000");
		assertThat(ordre.getExecuteLe()).isNotNull();
		assertThat(base.baseExecutions).singleElement().satisfies(e -> {
			assertThat(e.getNombreParts()).isEqualByComparingTo("40");
			assertThat(e.getValeurLiquidative()).isEqualByComparingTo("25");
			assertThat(e.getDateVl()).isEqualTo(MARDI);
			assertThat(e.getDateValeur()).isEqualTo(MARDI);
			assertThat(e.getProduit()).isEqualTo(Produit.AV);
		});
		assertThat(evenements("OrdreExecute")).singleElement().satisfies(e -> {
			assertThat(e.getCle()).isEqualTo(CONTRAT);
			assertThat(e.getTopic()).isEqualTo("cu-epargne.ordres-executes");
			assertThat(BoiteDEnvoiEnMemoire.contenu(e)).containsEntry("nombreParts", "40.000000")
					.containsEntry("sens", "ACHAT").containsEntry("support", UC).containsEntry("montant", "1000.00")
					.containsEntry("ordreId", ordre.getId().toString()).containsEntry("dateVl", "2026-12-01");
		});
	}

	@Test
	@DisplayName("Critère 6 : VL non publiée (jour férié, VL mensuelle) : l'ordre reste « en cours » et est exécuté à la "
			+ "VL suivante ; une VL antérieure au jour prévu n'est jamais utilisée (D1)")
	void critere6JourFerie() {
		Ordre ordre = versement(CONTRAT, "1000");

		nuit(MERCREDI);
		nuit(JEUDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EN_COURS);

		ordres.vl(UC, JEUDI, "26.00");
		nuit(VENDREDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(base.baseExecutions.getFirst().getDateVl()).isEqualTo(JEUDI);
	}

	@Test
	@DisplayName("ADR-001 section 4 : un ordre dont l'heure limite n'est pas passée n'est pas exécuté et reste annulable")
	void heureLimiteNonPassee() {
		ordres.vl(UC, MARDI, "25.00");
		Ordre ordre = versement(CONTRAT, "1000");
		recevoir(catalogueMisAJour(UUID.randomUUID(), MARDI));

		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.DEMANDE);
		assertThat(base.baseNonExecutes).isEmpty();
		ordres.heure(MERCREDI, 2);
		recevoir(catalogueMisAJour(UUID.randomUUID(), MERCREDI));
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThatThrownBy(() -> ordres.suivi.executer(UUID.randomUUID(), BigDecimal.ONE, null))
				.hasMessage("Ordre introuvable.");
	}

	@Test
	@DisplayName("Critère 7 : arbitrage d'une UC vers une autre : la vente est exécutée pour 1 980 € (80 parts à 24,75 € "
			+ "pour 2 000 € demandés), puis l'achat à la VL suivante pour 1 980 €")
	void critere7Arbitrage() {
		position(UC, "80");
		Ordre ordre = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, UC2, "2000");
		ordres.vl(UC, MARDI, "24.75");
		ordres.vl(UC2, MARDI, "48.00");

		nuit(MERCREDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
		assertThat(ordre.getMontantVente()).isEqualByComparingTo("1980");
		assertThat(ordre.getDateVlVente()).isEqualTo(MARDI);
		assertThat(base.baseExecutions).singleElement().satisfies(e -> {
			assertThat(e.getSens()).isEqualTo(Sens.VENTE);
			assertThat(e.getNombreParts()).isEqualByComparingTo("80");
		});

		ordres.vl(UC2, MERCREDI, "49.50");
		nuit(JEUDI);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(ordre.getMontantReel()).isEqualByComparingTo("1980");
		assertThat(ordre.getPartsReelles()).isEqualByComparingTo("40");
		assertThat(base.baseExecutions).hasSize(2);
		assertThat(base.baseExecutions.getLast().getDateVl()).isEqualTo(MERCREDI);
		assertThat(evenements("OrdreExecute")).hasSize(2);
	}

	@Test
	@DisplayName("Arbitrage vendu : le support de départ n'est plus bloqué ; sans VL suivante l'achat attend")
	void arbitrageVendu() {
		position(UC, "80");
		Ordre ordre = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, UC2, "2000");
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("0");
		ordres.vl(UC, MARDI, "25.00");
		nuit(MERCREDI);
		nuit(JEUDI);

		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
		assertThat(base.baseNonExecutes.getLast().getMotif()).isEqualTo(ExecutionDesOrdres.ACHAT_A_SUIVRE);
		// La vente sort du registre par CU-378 (RegistreIT) ; ici, seul le blocage disparaît.
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("2000");
		assertThatThrownBy(() -> ordres.service.annuler(ordre.getId())).isInstanceOf(AnnulationImpossible.class);
	}

	@Test
	@DisplayName("Critère 8 : rachat de 1 000 € demandé en euros : le nombre de parts vendues et le montant réel sont "
			+ "enregistrés et remplacent l'estimation")
	void critere8RachatEnEuros() {
		position(UC, "120");
		Ordre ordre = ordres.passer(CONTRAT, TypeOrdre.RACHAT, UC, null, "1000");
		ordres.vl(UC, MARDI, "26.80");

		nuit(MERCREDI);

		assertThat(ordre.getPartsReelles()).isEqualByComparingTo("37.313433");
		assertThat(ordre.getMontantReel()).isEqualByComparingTo("1000.00");
		assertThat(base.baseExecutions.getFirst().getSens()).isEqualTo(Sens.VENTE);
	}

	@Test
	@DisplayName("D4 : une vente ne dépasse jamais les parts détenues, même avec deux ventes la même nuit ; sans part, "
			+ "l'ordre est rejeté ; un ordre en parts vend ces parts à la VL")
	void ventePlafonnee() {
		position(UC, "80");
		Ordre premier = ordres.passer(CONTRAT, TypeOrdre.RACHAT, UC, null, "1500");
		Ordre second = ordres.passerEnParts(CONTRAT, TypeOrdre.RACHAT, UC, null, "20");
		Ordre autre = versement("PER-TEST-0009", "10");
		ordres.vl(UC, MARDI, "20.00");

		nuit(MERCREDI);

		assertThat(premier.getPartsReelles()).isEqualByComparingTo("75");
		assertThat(second.getPartsReelles()).isEqualByComparingTo("5");
		assertThat(second.getMontantReel()).isEqualByComparingTo("100");
		assertThat(autre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);

		ordres.vl(UC2, MARDI, "50.00");
		ordres.positions.enregistrerPositionTest("X-1", UC2, new BigDecimal("100"), null);
		Ordre rien = ordres.passer("X-1", TypeOrdre.RACHAT, UC2, null, "100");
		assertThat(rien.getStatut()).isEqualTo(StatutOrdre.DEMANDE);
		Ordre epuise = ordres.passer("X-2", TypeOrdre.VERSEMENT, null, UC2, "100");
		ordres.vl(UC2, MERCREDI, "50.00");
		nuit(JEUDI);
		assertThat(rien.getPartsReelles()).isEqualByComparingTo("2");
		assertThat(epuise.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(base.baseExecutions.getLast().getProduit()).isNull();
	}

	@Test
	@DisplayName("Critère 9 : ordre net rejeté (support suspendu) : les ordres concernés sont « rejeté » avec le motif, "
			+ "l'événement « ordre rejeté » est publié et le montant redevient disponible")
	void critere9Rejet() {
		position(UC, "120");
		Ordre rachat = ordres.passer(CONTRAT, TypeOrdre.RACHAT, UC, null, "1000");
		Ordre achat = versement("AV-TEST-0002", "200");
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("2000");
		ordres.vl(UC, MARDI, "25.00");
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, null));

		nuit(MERCREDI);

		assertThat(List.of(rachat, achat)).allSatisfy(o -> {
			assertThat(o.getStatut()).isEqualTo(StatutOrdre.REJETE);
			assertThat(o.getMotifRejet()).isEqualTo(BouchonSocieteDeGestion.SUSPENDU);
		});
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("3000");
		assertThat(evenements("OrdreRejete")).extracting(EvenementADistribuer::getCle).containsExactly(CONTRAT,
				"AV-TEST-0002");
		assertThat(BoiteDEnvoiEnMemoire.contenu(evenements("OrdreRejete").getFirst()))
				.containsEntry("motif", BouchonSocieteDeGestion.SUSPENDU).containsEntry("montant", "1000.00");
		assertThat(base.baseNets.getFirst().getReponse()).isEqualTo(ReponseNet.REJETE);
		assertThat(evenements("OrdreExecute")).isEmpty();
	}

	@Test
	@DisplayName("V9 (remplace D6) : un versement rejeté publie « OrdreRejete » (remboursé par le module Versement), sans "
			+ "alerte « à rembourser à la main »")
	void alerteVersementRejete() {
		position(UC, "120");
		ordres.passerEnParts(CONTRAT, TypeOrdre.RACHAT, UC, null, "1");
		versement("AV-TEST-0002", "200");
		ordres.vl(UC, MARDI, "25.00");
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, " qz0000000017 "));

		nuit(MERCREDI);

		verify(alertes, never()).signaler(eq(ExecutionDesOrdres.ORIGINE_ALERTE), startsWith("Versement rejeté"));
		assertThat(evenements("OrdreRejete")).anySatisfy(e -> assertThat(BoiteDEnvoiEnMemoire.contenu(e))
				.containsEntry("type", "VERSEMENT").containsEntry("montant", "200.00")
				.containsEntry("motif", BouchonSocieteDeGestion.SUSPENDU));
		assertThat(BoiteDEnvoiEnMemoire.contenu(evenements("OrdreRejete").getFirst())).containsEntry("nombreParts",
				"1.000000");
	}

	@Test
	@DisplayName("D7 : support d'arrivée suspendu ou retiré avant la vente : tout l'arbitrage est rejeté, aucune part "
			+ "vendue, montant disponible sur le support de départ")
	void arriveeSuspendueAvantLaVente() {
		position(UC, "120");
		Ordre suspendu = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, UC2, "1000");
		Ordre retire = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, "QZ0000000033", "500");
		ordres.retirer("QZ0000000033");
		ordres.vl(UC, MARDI, "25.00");
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC2));

		nuit(MERCREDI);

		assertThat(suspendu.getStatut()).isEqualTo(StatutOrdre.REJETE);
		assertThat(suspendu.getMotifRejet()).isEqualTo(ExecutionDesOrdres.ARRIVEE_SUSPENDUE);
		assertThat(retire.getMotifRejet()).isEqualTo(ExecutionDesOrdres.SUPPORT_RETIRE);
		assertThat(base.baseExecutions).isEmpty();
		assertThat(base.baseNets).isEmpty();
		assertThat(ordres.service.montantDisponible(CONTRAT, UC)).isEqualByComparingTo("3000");
		verify(alertes, never()).signaler(any(), any());
	}

	@Test
	@DisplayName("D7 : support d'arrivée suspendu entre la vente et l'achat : montant « en attente de décision », alerte, "
			+ "pas de rachat automatique, et l'ordre n'est pas repris les nuits suivantes")
	void arriveeSuspendueApresLaVente() {
		position(UC, "80");
		Ordre ordre = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, UC2, "2000");
		ordres.vl(UC, MARDI, "24.75");
		nuit(MERCREDI);
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC2));
		ordres.vl(UC2, MERCREDI, "49.50");
		nuit(JEUDI);

		assertThat(base.baseEnAttente).singleElement().satisfies(a -> {
			assertThat(a.getMontant()).isEqualByComparingTo("1980");
			assertThat(a.getStatut()).isEqualTo("EN_ATTENTE_DE_DECISION");
			assertThat(a.getSupportArrivee()).isEqualTo(UC2);
		});
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
		verify(alertes).signaler(eq(ExecutionDesOrdres.ORIGINE_ALERTE), contains("1980.00 € obtenus"));

		societe.choisir(new Scenario(ReponseSimulee.ACCEPTATION, null));
		nuit(VENDREDI);
		assertThat(base.baseExecutions).hasSize(1);
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
	}

	@Test
	@DisplayName("PO 30/11 : support retiré après la demande : seul l'ordre de ce support est rejeté (« OrdreRejete », "
			+ "remboursé par le module Versement, V9), même sans VL ; après la vente d'un arbitrage, montant en attente de décision")
	void supportRetireApresLaDemande() {
		position(UC, "80");
		Ordre retire = ordres.passer("AV-TEST-0002", TypeOrdre.VERSEMENT, null, UC2, "60");
		Ordre autreLigne = versement("AV-TEST-0002", "40");
		Ordre arbitrage = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, "QZ0000000033", "1000");
		ordres.vl(UC, MARDI, "25.00");
		ordres.retirer(UC2);
		nuit(MERCREDI);

		assertThat(retire.getStatut()).isEqualTo(StatutOrdre.REJETE);
		assertThat(retire.getMotifRejet()).isEqualTo("Support retiré du catalogue");
		assertThat(autreLigne.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(evenements("OrdreRejete")).anySatisfy(e -> assertThat(BoiteDEnvoiEnMemoire.contenu(e))
				.containsEntry("ordreId", retire.getId().toString()).containsEntry("motif", "Support retiré du catalogue"));
		assertThat(arbitrage.getMontantVente()).isEqualByComparingTo("1000");

		ordres.retirer("QZ0000000033");
		nuit(JEUDI);
		assertThat(base.baseEnAttente).singleElement()
				.satisfies(a -> assertThat(a.getMotif()).isEqualTo("Support retiré du catalogue"));
		assertThat(arbitrage.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
	}

	@Test
	@DisplayName("PO 30/11 : « catalogue mis à jour » d'hier lu après minuit : ignoré, les ordres attendent, l'équipe est "
			+ "alertée (date attendue, date reçue) ; pas d'alerte au premier démarrage ni pour un jour déjà exécuté")
	void alerteCatalogueDUneAutreDate() {
		ordres.heure(MERCREDI, 2);
		recevoir(catalogueMisAJour(UUID.randomUUID(), MARDI));
		verify(alertes, never()).signaler(any(), any());
		nuit(MERCREDI);
		ordres.heure(VENDREDI, 0);
		recevoir(catalogueMisAJour(UUID.randomUUID(), MERCREDI));
		verify(alertes, never()).signaler(any(), any());

		recevoir(catalogueMisAJour(UUID.randomUUID(), JEUDI));

		verify(alertes).signaler(eq(ExecutionDesOrdres.ORIGINE_ALERTE),
				contains("date attendue 2026-12-04, date reçue 2026-12-03"));
		assertThat(base.baseJours).containsOnlyKeys(MERCREDI);
	}

	@Test
	@DisplayName("PO 30/11 : chaîne suspendue (EXECUTION_ACTIVE=false) : « catalogue mis à jour » n'exécute rien et n'alerte pas")
	void chaineSuspendue() {
		Ordre ordre = versement(CONTRAT, "1000");
		ordres.vl(UC, MARDI, "25.00");
		ordres.heure(MERCREDI, 2);
		new DemarrageExecution(execution, ordres.boite.evenements(), ordres.boite.configuration(), ordres.dateMetier,
				base.jours, alertes, false).recevoir(new ConsumerRecord<>("cu-epargne.catalogue", 0, 0L, "cle",
						catalogueMisAJour(UUID.randomUUID(), MERCREDI)));

		assertThat(base.baseJours).isEmpty();
		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.DEMANDE);
		verify(alertes, never()).signaler(any(), any());
	}

	@Test
	@DisplayName("Critère 10 : versement sur le fonds en euros : crédité en euros à sa date de valeur (date d'exécution "
			+ "prévue), sans attendre de VL ni ordre net ; le produit vient du contrat")
	void critere10FondsEnEuros() {
		when(gestion.produit("CONTRAT-1")).thenReturn(Optional.of(Produit.PER));
		Ordre ordre = ordres.passer("CONTRAT-1", TypeOrdre.VERSEMENT, null, FondsEuros.CODE, "500");

		nuit(MERCREDI);

		assertThat(ordre.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(ordre.getMontantReel()).isEqualByComparingTo("500");
		assertThat(ordre.getPartsReelles()).isNull();
		assertThat(base.baseExecutions).singleElement().satisfies(e -> {
			assertThat(e.getDateValeur()).isEqualTo(MARDI);
			assertThat(e.getCodeSupport()).isEqualTo("FONDS_EUROS");
			assertThat(e.getNombreParts()).isNull();
			assertThat(e.getValeurLiquidative()).isNull();
			assertThat(e.getProduit()).isEqualTo(Produit.PER);
		});
		assertThat(BoiteDEnvoiEnMemoire.contenu(evenements("OrdreExecute").getFirst())).doesNotContainKey("nombreParts")
				.containsEntry("dateValeur", "2026-12-01");
		assertThat(base.baseNets).isEmpty();
	}

	@Test
	@DisplayName("Fonds en euros : rachat plafonné à l'encours, rejeté sans encours ; arbitrage vers une UC (débit et "
			+ "achat à la VL) et d'une UC vers le fonds en euros (vente et crédit)")
	void fondsEnEurosRachatEtArbitrages() {
		ordres.positions.enregistrerPositionTest(CONTRAT, FondsEuros.CODE, new BigDecimal("5000"), null);
		position(UC, "40");
		Ordre rachat = ordres.passer(CONTRAT, TypeOrdre.RACHAT, FondsEuros.CODE, null, "1000");
		Ordre versUc = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, FondsEuros.CODE, UC2, "2000");
		Ordre versFonds = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, FondsEuros.CODE, "1000");
		nuit(MERCREDI);
		assertThat(rachat.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(versUc.getStatut()).isEqualTo(StatutOrdre.EN_COURS);
		assertThat(versFonds.getStatut()).isEqualTo(StatutOrdre.EN_COURS);

		ordres.vl(UC, MARDI, "25.00");
		ordres.vl(UC2, MARDI, "50.00");
		nuit(JEUDI);
		assertThat(versUc.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(versUc.getPartsReelles()).isEqualByComparingTo("40");
		assertThat(versFonds.getStatut()).isEqualTo(StatutOrdre.EXECUTE);
		assertThat(versFonds.getMontantReel()).isEqualByComparingTo("1000");
		assertThat(base.baseExecutions).hasSize(5);
		assertThat(base.baseExecutions.stream().filter(e -> e.getCodeSupport().equals(FondsEuros.CODE)))
				.hasSize(3);

		assertThatThrownBy(() -> ordres.passerEnParts(CONTRAT, TypeOrdre.RACHAT, FondsEuros.CODE, null, "1"))
				.isInstanceOf(DemandeInvalide.class).hasMessageContaining("n'a pas de parts");
	}

	@Test
	@DisplayName("Critère 11 : tous les ordres du jour traités, l'événement « exécution du jour terminée » est publié, "
			+ "clé = date métier, avec le nombre d'ordres exécutés")
	void critere11Terminee() {
		versement(CONTRAT, "1000");
		versement("AV-TEST-0002", "500");
		ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC2, "100");
		ordres.vl(UC, MARDI, "25.00");

		nuit(MERCREDI);

		assertThat(evenements("ExecutionDuJourTerminee")).singleElement().satisfies(e -> {
			assertThat(e.getCle()).isEqualTo("2026-12-02");
			assertThat(e.getTopic()).isEqualTo("cu-epargne.ordres-executes");
			assertThat(BoiteDEnvoiEnMemoire.contenu(e)).containsEntry("ordresExecutes", 2)
					.containsEntry("ordresRejetes", 0).containsEntry("ordresEnCours", 1);
		});
		assertThat(ordres.boite.contenu().getLast().getType()).isEqualTo("ExecutionDuJourTerminee");
		assertThat(base.baseJours.get(MERCREDI)).satisfies(j -> {
			assertThat(j.getExecutes()).isEqualTo(2);
			assertThat(j.getRestesEnCours()).isEqualTo(1);
			assertThat(j.getFin()).isNotNull();
		});
	}

	@Test
	@DisplayName("Aucun ordre : l'exécution se termine et l'événement « exécution du jour terminée » est publié à zéro")
	void aucunOrdre() {
		nuit(MERCREDI);
		assertThat(BoiteDEnvoiEnMemoire.contenu(evenements("ExecutionDuJourTerminee").getFirst()))
				.containsEntry("ordresExecutes", 0);
	}

}
