package com.example.compteunique.execution;

import static com.example.compteunique.rachat.RachatsEnMemoire.CONTRAT;
import static com.example.compteunique.rachat.RachatsEnMemoire.FE;
import static com.example.compteunique.rachat.RachatsEnMemoire.JETON;
import static com.example.compteunique.rachat.RachatsEnMemoire.UC;
import static com.example.compteunique.rachat.RachatsEnMemoire.UC2;
import static com.example.compteunique.rachat.RachatsEnMemoire.demande;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.evenements.BoiteDEnvoiEnMemoire;
import com.example.compteunique.evenements.EvenementADistribuer;
import com.example.compteunique.execution.BouchonSocieteDeGestion.ReponseSimulee;
import com.example.compteunique.execution.BouchonSocieteDeGestion.Scenario;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.rachat.OptionFiscale;
import com.example.compteunique.rachat.Paiement;
import com.example.compteunique.rachat.Rachats.Demande;
import com.example.compteunique.rachat.Rachats.Vue;
import com.example.compteunique.rachat.RachatsEnMemoire;
import com.example.compteunique.rachat.SuiviRachats.RachatSuivi;
import com.example.compteunique.registre.LectureOrdresExecutes;

// AV-11 (CU-340) : rachats signés puis exécutés par la vraie chaîne de nuit (ExecutionDesOrdres, non modifiée), lus par
// le vrai registre, calculés et versés ; suivi « Mes rachats ».
class RachatsExecutionTest {

	private static final LocalDate LUNDI = LocalDate.of(2026, 11, 30);
	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final LocalDate MERCREDI = LocalDate.of(2026, 12, 2);
	private static final LocalDate JEUDI = LocalDate.of(2026, 12, 3);
	private static final LocalDate ANCIEN = LocalDate.of(2017, 6, 1);
	private static final LocalDate RECENT = LocalDate.of(2024, 6, 1);

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final DepotsExecution base = new DepotsExecution();
	private final ModeDeGestion gestionExecution = mock(ModeDeGestion.class);
	private final BouchonSocieteDeGestion societe = new BouchonSocieteDeGestion(base.scenarios, ordres.dateMetier, true);
	private final ExecutionDesOrdres execution = new ExecutionDesOrdres(ordres.suivi, ordres.catalogue,
			ordres.positions, societe, gestionExecution, ordres.decimales, ordres.dateMetier, ordres.boite.evenements(),
			mock(AlertesEquipe.class), base.jours, base.nets, base.executions, base.nonExecutes, base.enAttente);
	private final LectureOrdresExecutes registre = new LectureOrdresExecutes(ordres.registre, ordres.boite.evenements(),
			ordres.boite.configuration());
	private final RachatsEnMemoire r = new RachatsEnMemoire(ordres, new OrdresExecutes(base.executions));

	/** Contrat de 50 000 € pour 40 000 € versés : 15 000 € de fonds en euros et 1 000 parts passées de 25 à 35 €. */
	@BeforeEach
	void contratAvecGains() {
		when(gestionExecution.produit(anyString())).thenReturn(Optional.of(Produit.AV));
		ordres.heure(LUNDI, 9);
		ordres.vl(UC, LUNDI, "25.00");
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, ANCIEN);
		ordres.positions.enregistrerPositionTest(CONTRAT, FE, new BigDecimal("15000"), null);
		ordres.positions.enregistrerPositionTest(CONTRAT, UC, null, new BigDecimal("1000"));
		ordres.vl(UC, LUNDI, "35.00");
		ordres.heure(MARDI, 10);
	}

	/** Exécution, puis registre (messages dans le désordre), puis calcul ; chaque message est reçu deux fois. */
	private void nuit(LocalDate jour) {
		ordres.heure(jour, 2);
		int avant = ordres.boite.contenu().size();
		execution.executer(jour, UUID.randomUUID());
		List<EvenementADistribuer> executes = new ArrayList<>(
				ordres.boite.contenu().subList(avant, ordres.boite.contenu().size()));
		Collections.reverse(executes);
		executes.addAll(List.copyOf(executes));
		int apres = ordres.boite.contenu().size();
		executes.forEach(e -> registre.recevoir(message(e)));
		List<EvenementADistribuer> calcules = List
				.copyOf(ordres.boite.contenu().subList(apres, ordres.boite.contenu().size()));
		calcules.forEach(e -> r.calcul.recevoir(message(e)));
		calcules.forEach(e -> r.calcul.recevoir(message(e)));
	}

	private void nuitEtVirement(LocalDate jour) {
		nuit(jour);
		r.virements.verser();
		r.virements.verser();
	}

	private static ConsumerRecord<String, String> message(EvenementADistribuer e) {
		return new ConsumerRecord<>("t", 0, 0, e.getCle(), BoiteDEnvoiEnMemoire.message(e));
	}

	private RachatSuivi suivi() {
		return r.suivi.duContrat(CONTRAT).getFirst();
	}

	private void verifier(Paiement p, String gains, String abattement, String impot, String sociaux, String net) {
		assertThat(p.getGains()).isEqualByComparingTo(gains);
		assertThat(p.getAbattement()).isEqualByComparingTo(abattement);
		assertThat(p.getImpot()).isEqualByComparingTo(impot);
		assertThat(p.getPrelevementsSociaux()).isEqualByComparingTo(sociaux);
		assertThat(p.getNet()).isEqualByComparingTo(net);
	}

	@Test
	@DisplayName("Critères 1, 2, 11, 15 et 19 : deux supports vendus, messages en désordre et reçus deux fois : primes nettes "
			+ "de 40 000 € à 32 000 €, un seul virement de 9 656 € sur le compte courant, suivi « exécuté » et daté")
	void rachatExecuteEtVerse() {
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, null));
		assertThat(suivi().supports()).allSatisfy(s -> assertThat(s.statut()).isEqualTo("demandé"));
		assertThat(suivi().virements()).isEmpty();

		nuitEtVirement(MERCREDI);

		assertThat(ordres.registre.primesNettes(CONTRAT)).isEqualByComparingTo("32000");
		assertThat(r.paiements).singleElement().satisfies(p -> {
			verifier(p, "2000", "2000", "0", "344", "9656");
			assertThat(p.getStatut()).isEqualTo(Paiement.Statut.VERSE);
			assertThat(p.getOrdres()).hasSize(2);
			assertThat(p.getValeurAvant()).isEqualByComparingTo("50000");
			assertThat(p.getPrimesAvant()).isEqualByComparingTo("40000");
		});
		assertThat(r.mouvements).singleElement().satisfies(m -> {
			assertThat(m.getType()).isEqualTo(Mouvement.RACHAT_EPARGNE);
			assertThat(m.getMontantCentimes()).isEqualTo(965_600L);
		});
		verify(r.compte).crediter(965_600L, ordres.dateMetier.maintenant().toOffsetDateTime());
		assertThat(suivi().supports()).allSatisfy(s -> {
			assertThat(s.statut()).isEqualTo("exécuté");
			assertThat(s.estimation()).isFalse();
		});
		assertThat(suivi().virements()).singleElement().satisfies(v -> {
			assertThat(v.verseLe()).isEqualTo(MERCREDI);
			assertThat(v.montants().net()).isEqualByComparingTo("9656");
		});
	}

	@Test
	@DisplayName("Critères 3 et 4 après exécution : PFU, 600 € prélevés ; barème, 344 € prélevés et impôt vide")
	void moinsDeHuitAns() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, RECENT);
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, OptionFiscale.PFU));

		nuitEtVirement(MERCREDI);

		verifier(r.paiements.getFirst(), "2000", "0", "256", "344", "9400");
		assertThat(r.credite()).isEqualTo(940_000L);
	}

	@Test
	@DisplayName("Critère 4 après exécution : barème, impôt ni calculé ni prélevé")
	void baremeExecute() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, RECENT);
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, OptionFiscale.BAREME));

		nuitEtVirement(MERCREDI);

		assertThat(r.paiements.getFirst().getImpot()).isNull();
		assertThat(r.paiements.getFirst().getNet()).isEqualByComparingTo("9656");
		assertThat(suivi().virements().getFirst().montants().impot()).isNull();
	}

	@Test
	@DisplayName("Critère 6 : deux rachats la même nuit : deux virements ; le second est calculé après le premier et n'utilise "
			+ "que l'abattement restant ; l'année suivante, l'abattement est de nouveau entier")
	void abattementAnnuel() {
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("20000", null, null));
		r.racheter(demande("10000", null, null));

		nuitEtVirement(MERCREDI);

		assertThat(r.paiements).hasSize(2);
		verifier(r.paiements.get(0), "4000", "4000", "0", "688", "19312");
		verifier(r.paiements.get(1), "2000", "600", "105", "344", "9551");
		assertThat(r.paiements.get(1).getValeurAvant()).isEqualByComparingTo("30000");
		assertThat(r.mouvements).hasSize(2);

		LocalDate janvier = LocalDate.of(2027, 1, 12);
		ordres.heure(janvier, 10);
		ordres.vl(UC, janvier, "35.00");
		Vue vue = r.racheter(demande("10000", null, null));
		assertThat(vue.abattementRestant()).isEqualByComparingTo("2600");
		nuitEtVirement(janvier.plusDays(1));
		assertThat(r.paiements.get(2).getAbattement()).isEqualByComparingTo("2000");
	}

	@Test
	@DisplayName("Critère 7 : contrat sans gain à l'exécution : aucun prélèvement, tout est versé")
	void sansGain() {
		ordres.vl(UC, MARDI, "20.00");
		r.racheter(demande("1000", FE, null));

		nuitEtVirement(MERCREDI);

		verifier(r.paiements.getFirst(), "0", "0", "0", "0", "1000");
	}

	@Test
	@DisplayName("Critère 13 : UC estimée à 27,10 € et exécutée à 26,80 € : contrat, gains, prélèvements et net recalculés")
	void valeurDExecution() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, RECENT);
		ordres.vl(UC, LUNDI, "27.10");
		Demande demande = demande("26000", UC, null);
		Vue vue = r.racheter(demande);
		// 26 000 × (42 100 − 40 000) / 42 100
		assertThat(vue.gains()).isEqualByComparingTo("1296.91");
		ordres.vl(UC, MARDI, "26.80");

		nuitEtVirement(MERCREDI);

		assertThat(base.baseExecutions).singleElement()
				.satisfies(e -> assertThat(e.getNombreParts()).isEqualByComparingTo("970.149254"));
		// 26 000 × (41 800 − 40 000) / 41 800 = 1 119,62 ; impôt 143,31 ; sociaux 192,57
		verifier(r.paiements.getFirst(), "1119.62", "0", "143.31", "192.57", "25664.12");
		assertThat(suivi().estimation().net()).isEqualByComparingTo(vue.net());
		assertThat(suivi().virements().getFirst().montants().net()).isEqualByComparingTo("25664.12");
	}

	@Test
	@DisplayName("Critère 13, parts insuffisantes : la VL baisse, le montant vendu est plafonné et le net calculé dessus")
	void montantPlafonne() {
		ordres.vl(UC, LUNDI, "27.10");
		r.racheter(demande("27100", UC, null));
		ordres.vl(UC, MARDI, "26.80");

		nuitEtVirement(MERCREDI);

		assertThat(r.paiements.getFirst().getMontant()).isEqualByComparingTo("26800");
		assertThat(suivi().supports().getFirst().montant()).isEqualByComparingTo("26800");
	}

	@Test
	@DisplayName("Critère 14 : support suspendu : « rejeté » avec le motif, rien de versé, aucun abattement, disponible rendu ; "
			+ "l'option de l'année est libérée")
	void rejete() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, RECENT);
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC));
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", UC, OptionFiscale.BAREME));
		assertThat(r.service.preparer(JETON, CONTRAT).optionFixee()).isEqualTo(OptionFiscale.BAREME);

		nuitEtVirement(MERCREDI);

		assertThat(suivi().supports()).singleElement().satisfies(s -> {
			assertThat(s.statut()).isEqualTo("rejeté");
			assertThat(s.motif()).isNotBlank();
		});
		assertThat(r.paiements).isEmpty();
		assertThat(r.mouvements).isEmpty();
		assertThat(r.annees.values()).allSatisfy(a -> assertThat(a.getAbattementUtilise()).isZero());
		assertThat(r.service.preparer(JETON, CONTRAT)).satisfies(p -> {
			assertThat(p.disponible()).isEqualByComparingTo("50000");
			assertThat(p.optionFixee()).isNull();
		});
	}

	@Test
	@DisplayName("Option fixée par un rachat rejeté mais reprise par un second de la même année : elle reste")
	void optionReprise() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, RECENT);
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC));
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("1000", UC, OptionFiscale.BAREME));
		r.racheter(demande("1000", FE, null));

		nuitEtVirement(MERCREDI);

		assertThat(r.service.preparer(JETON, CONTRAT).optionFixee()).isEqualTo(OptionFiscale.BAREME);
		assertThat(r.paiements).singleElement().satisfies(p -> assertThat(p.getImpot()).isNull());
	}

	@Test
	@DisplayName("Critère 15 : un support rejeté n'empêche pas de payer l'autre ; prélèvements sur le montant vendu seulement")
	void unSupportRejete() {
		societe.choisir(new Scenario(ReponseSimulee.SUPPORT_SUSPENDU, UC));
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, null));

		nuitEtVirement(MERCREDI);

		assertThat(suivi().supports()).extracting(s -> s.statut()).containsExactlyInAnyOrder("exécuté", "rejeté");
		verifier(r.paiements.getFirst(), "600", "600", "0", "103.20", "2896.80");
		assertThat(r.credite()).isEqualTo(289_680L);
	}

	@Test
	@DisplayName("Prix publié plus tard : un premier virement, puis un second à la nuit où le prix arrive")
	void prixPublieePlusTard() {
		ordres.positions.enregistrerPositionTest(CONTRAT, FE, new BigDecimal("0.01"), null);
		r.racheter(demande("10000", null, null));

		nuitEtVirement(MERCREDI);
		assertThat(r.mouvements).hasSize(1);
		assertThat(suivi().supports()).extracting(s -> s.statut()).contains("exécuté").doesNotContain("rejeté");

		ordres.vl(UC, MERCREDI, "35.00");
		nuitEtVirement(JEUDI);
		assertThat(r.mouvements).hasSize(2);
		assertThat(r.demandes.values()).allSatisfy(d -> assertThat(d.getTraiteLe()).isNotNull());
	}

	@Test
	@DisplayName("Signé en décembre, exécuté en janvier : l'option déjà fixée pour la nouvelle année s'applique")
	void changementDAnnee() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, RECENT);
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("1000", UC, OptionFiscale.PFU)); // option 2026 : PFU
		nuitEtVirement(MERCREDI);
		LocalDate janvier = LocalDate.of(2027, 1, 5);
		LocalDate decembre = LocalDate.of(2026, 12, 30);
		ordres.heure(decembre, 10);
		r.racheter(demande("1000", UC, null)); // prévu en 2026, le prix n'arrive qu'en janvier
		ordres.heure(janvier, 10);
		r.racheter(demande("1000", FE, OptionFiscale.BAREME)); // option 2027 : barème
		ordres.vl(UC, janvier, "35.00");

		nuitEtVirement(janvier.plusDays(1));

		assertThat(r.paiements).hasSize(3).filteredOn(p -> p.getJourExecution().getYear() == 2027)
				.allSatisfy(p -> assertThat(p.getOptionFiscale()).isEqualTo(OptionFiscale.BAREME));
	}

	@Test
	@DisplayName("Argent en transit : pendant un arbitrage UC vers UC, gains calculés sur tout le contrat")
	void argentEnTransit() {
		ordres.vl(UC2, LUNDI, "50.00");
		ordres.passer(CONTRAT, com.example.compteunique.ordres.TypeOrdre.ARBITRAGE, UC, UC2, "17500");
		ordres.vl(UC, MARDI, "35.00");
		nuit(MERCREDI);
		ordres.heure(MERCREDI, 10);
		ordres.vl(UC, MERCREDI, "35.00");

		Vue vue = r.racheter(demande("10000", FE, null));
		assertThat(vue.gains()).isEqualByComparingTo("2000");
		nuitEtVirement(JEUDI);

		assertThat(r.paiements.getFirst().getGains()).isEqualByComparingTo("2000");
	}

	@Test
	@DisplayName("Gel des avoirs avant le virement : bloqué, alerte à l'équipe, jamais débloqué tout seul ; la cliente voit "
			+ "seulement un virement pas encore fait")
	void gelAvantLeVirement() {
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, null));
		r.conformite(Statut.BLOQUE, "x");
		nuitEtVirement(MERCREDI);

		assertThat(r.paiements.getFirst().getStatut()).isEqualTo(Paiement.Statut.BLOQUE);
		verify(r.alertes).signaler(any(), contains("gel des avoirs"));
		r.conformite(Statut.VALIDE, null);
		nuitEtVirement(JEUDI);
		assertThat(r.mouvements).isEmpty();
		assertThat(suivi().virements().getFirst().verseLe()).isNull();
		assertThat(r.paiements.getFirst().getAbattement()).isEqualByComparingTo("2000");
	}

	@Test
	@DisplayName("Service de contrôle sans réponse : alerte, virement repris la nuit suivante seulement, une seule fois")
	void sansReponseRepris() {
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, null));
		r.conformite(Statut.EN_ATTENTE, "x");
		nuitEtVirement(MERCREDI);
		assertThat(r.paiements.getFirst().getStatut()).isEqualTo(Paiement.Statut.A_REPRENDRE);
		verify(r.alertes).signaler(any(), contains("sans réponse"));

		r.conformite(Statut.VALIDE, null);
		r.virements.verser();
		assertThat(r.mouvements).isEmpty();
		nuitEtVirement(JEUDI);
		assertThat(r.credite()).isEqualTo(965_600L);
	}

	@Test
	@DisplayName("Compte courant inactif : rien de crédité, alerte ; une panne sur un virement est signalée")
	void compteInactif() {
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, null));
		when(r.compte.isActif()).thenReturn(false);
		nuit(MERCREDI);
		when(r.conformite.controlerRachat(any(), any())).thenThrow(new IllegalStateException("panne"));
		r.virements.verser();
		verify(r.alertes).signalerUneFois(any(), contains("échec technique"));

		org.mockito.Mockito.reset(r.conformite);
		r.conformite(Statut.VALIDE, null);
		r.virements.verser();

		assertThat(r.paiements.getFirst().getStatut()).isEqualTo(Paiement.Statut.ECHEC);
		verify(r.compte, never()).crediter(org.mockito.ArgumentMatchers.anyLong(), any());
		verify(r.alertes).signaler(any(), contains("à verser à la main"));
	}

	@Test
	@DisplayName("Rachat exécuté mais absent du registre : rien n'est calculé ni versé, alerte ; il est payé quand il arrive")
	void absentDuRegistre() {
		ordres.vl(UC, MARDI, "35.00");
		r.racheter(demande("10000", null, null));
		ordres.heure(MERCREDI, 2);
		int avant = ordres.boite.contenu().size();
		execution.executer(MERCREDI, UUID.randomUUID());
		List<EvenementADistribuer> retard = List
				.copyOf(ordres.boite.contenu().subList(avant, ordres.boite.contenu().size()));

		assertThat(r.calcul.calculer(MERCREDI)).isZero();
		verify(r.alertes).signalerUneFois(any(), contains("absent du registre"));

		retard.forEach(e -> registre.recevoir(message(e)));
		ordres.heure(JEUDI, 2);
		assertThat(r.calcul.calculer(JEUDI)).isEqualTo(1);
		verify(r.alertes).signaler(any(), contains("repris le"));
		r.virements.verser();
		assertThat(r.credite()).isEqualTo(965_600L);
	}

}
