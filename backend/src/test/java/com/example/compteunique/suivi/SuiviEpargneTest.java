package com.example.compteunique.suivi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.arbitrage.Arbitrages;
import com.example.compteunique.arbitrage.Arbitrages.ArbitrageSuivi;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.ordres.StatutOrdre;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.rachat.SuiviRachats;
import com.example.compteunique.registre.MouvementRegistre.Operation;
import com.example.compteunique.registre.MouvementRegistre.Sens;
import com.example.compteunique.registre.MouvementRegistre.Type;
import com.example.compteunique.suivi.SuiviEpargne.ContratRefuse;
import com.example.compteunique.suivi.SuiviEpargne.Detail;
import com.example.compteunique.suivi.SuiviEpargne.LigneSupport;
import com.example.compteunique.tarifs.TauxContrat;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;
import com.example.compteunique.versement.EncaissementsVersementsLibres;
import com.example.compteunique.versement.RemboursementVersements;

// AV-09 (CU-334) et PER-10 (CU-317) : un test par critère d'acceptation et par décision du PO (02/12/2026, S1 à S10),
// sur le vrai registre (TECH-10) et le vrai module Ordres, tables en mémoire.
class SuiviEpargneTest {

	private static final LocalDate VEILLE = LocalDate.of(2026, 12, 1);
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 2);
	private static final String CONTRAT = "AV-1A2B3C4D";
	private static final String UC = "QZ0000000017";
	private static final String UC2 = "QZ0000000025";
	private static final String FE = FondsEuros.CODE;

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final TauxDuContrat taux = mock(TauxDuContrat.class);
	private final RemboursementVersements remboursements = mock(RemboursementVersements.class);
	private final OrdresExecutes executions = mock(OrdresExecutes.class);
	private final EncaissementsVersementsLibres libres = mock(EncaissementsVersementsLibres.class);
	private final DatesDeVersement dates = new DatesDeVersement(executions, libres, ordres.contratsSouscrits,
			ordres.service);
	private final Arbitrages arbitrages = mock(Arbitrages.class);
	private final SuiviEpargne suivi = new SuiviEpargne(gestion, ordres.registre, ordres.catalogue, ordres.service, taux,
			ordres.dateMetier, remboursements, dates, arbitrages, mock(SuiviRachats.class));

	@BeforeEach
	void cliente() {
		ordres.heure(JOUR, 15);
		contrat(Produit.AV, ModeGestion.LIBRE);
		when(taux.lire(CONTRAT)).thenThrow(new TauxDuContrat.TauxNonEnregistres());
	}

	private void contrat(Produit produit, ModeGestion mode) {
		when(gestion.contrats("jeton")).thenReturn(List.of(new LigneContrat(produit, CONTRAT,
				OffsetDateTime.parse("2026-11-27T10:00:00+01:00"), mode, ProfilGestion.EQUILIBRE)));
	}

	private void mouvement(Type type, Sens sens, String support, String parts, String vl, String montant,
			LocalDate dateValeur) {
		ordres.registre.enregistrerOrdreExecute(UUID.randomUUID(), JOUR, new Operation(CONTRAT, support, type, sens,
				parts == null ? null : new BigDecimal(parts), vl == null ? null : new BigDecimal(vl),
				new BigDecimal(montant), dateValeur));
	}

	private void versement(String support, String parts, String vl, String montant, LocalDate dateValeur) {
		mouvement(Type.VERSEMENT, Sens.ACHAT, support, parts, vl, montant, dateValeur);
	}

	private Detail detail() {
		return suivi.detail("jeton", CONTRAT);
	}

	private LigneSupport ligne(String support) {
		return detail().supports().stream().filter(l -> l.codeSupport().equals(support)).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("AV-09 critère 1 : 120 parts au PMP de 25,00 €, cours 27,10 € → 3 000 € investis, 3 252 € de valeur "
			+ "actuelle, gain +252 € (+8,40 %)")
	void av09Critere1Gain() {
		versement(UC, "120", "25.00", "3000.00", VEILLE);
		ordres.vl(UC, VEILLE, "25.00");
		ordres.vl(UC, JOUR, "27.10");

		LigneSupport uc = ligne(UC);
		assertThat(uc.nombreParts()).isEqualByComparingTo("120");
		assertThat(uc.prixMoyen()).isEqualByComparingTo("25.00");
		assertThat(uc.sommeInvestie()).isEqualByComparingTo("3000.00");
		assertThat(uc.valeurActuelle()).isEqualByComparingTo("3252.00");
		assertThat(uc.gain()).isEqualByComparingTo("252.00");
		assertThat(uc.gainPct()).isEqualByComparingTo("8.40");
	}

	@Test
	@DisplayName("CU-541 : 0,013493 part à 92,16 € pour 1,25 € investis → −0,01 € et −0,52 % (gain en % sur les "
			+ "montants exacts, pas sur le gain arrondi : −0,80 %)")
	void cu541GainPctSurMontantsExacts() {
		versement(UC, "0.013493", "92.64", "1.25", VEILLE);
		ordres.vl(UC, VEILLE, "92.64");
		ordres.vl(UC, JOUR, "92.16");

		LigneSupport uc = ligne(UC);
		assertThat(uc.valeurActuelle()).isEqualByComparingTo("1.24");
		assertThat(uc.gain()).isEqualByComparingTo("-0.01");
		assertThat(uc.gainPct()).isEqualByComparingTo("-0.52");
	}

	@Test
	@DisplayName("AV-09 critère 2 et S2 : cours 27,10 € contre 26,89 € la veille → variation +0,78 %, depuis la VL de la "
			+ "veille ; baisse → variation négative")
	void av09Critere2Variation() {
		versement(UC, "120", "25.00", "3000.00", VEILLE);
		versement(UC2, "10", "50.00", "500.00", VEILLE);
		ordres.vl(UC, VEILLE, "26.89");
		ordres.vl(UC, JOUR, "27.10");
		ordres.vl(UC2, VEILLE, "50.00");
		ordres.vl(UC2, JOUR, "49.00");

		assertThat(ligne(UC).variationPct()).isEqualByComparingTo("0.78");
		assertThat(ligne(UC).variationDepuis()).isEqualTo(VEILLE);
		assertThat(ligne(UC).dateVl()).isEqualTo(JOUR);
		assertThat(ligne(UC2).variationPct()).isEqualByComparingTo("-2.00");
	}

	@Test
	@DisplayName("S2 : une seule VL connue → ni variation ni gain du jour (« — » à l'écran)")
	void s2UneSeuleVl() {
		versement(UC, "120", "25.00", "3000.00", JOUR);
		ordres.vl(UC, JOUR, "25.00");

		assertThat(ligne(UC).variationPct()).isNull();
		assertThat(ligne(UC).variationDepuis()).isNull();
		assertThat(ligne(UC).gainDuJour()).isNull();
	}

	@Test
	@DisplayName("AV-09 critère 3 et S3 : un achat supplémentaire recalcule le PMP en moyenne pondérée (120 à 25,00 + 40 à "
			+ "27,50 → 160 parts, PMP 25,63, 4 100 € investis) ; les parts achetées le jour ne créent pas de gain du jour")
	void av09Critere3Pmp() {
		versement(UC, "120", "25.00", "3000.00", VEILLE);
		versement(UC, "40", "27.50", "1100.00", JOUR);
		ordres.vl(UC, VEILLE, "25.00");
		ordres.vl(UC, JOUR, "27.50");

		LigneSupport uc = ligne(UC);
		assertThat(uc.nombreParts()).isEqualByComparingTo("160");
		assertThat(uc.prixMoyen()).isEqualByComparingTo("25.63");
		assertThat(uc.sommeInvestie()).isEqualByComparingTo("4100.00");
		assertThat(uc.valeurActuelle()).isEqualByComparingTo("4400.00");
		// 120 parts détenues à la date de la VL précédente × (27,50 − 25,00), pas 160.
		assertThat(uc.gainDuJour()).isEqualByComparingTo("300.00");
	}

	@Test
	@DisplayName("AV-09 critère 4 : un arbitrage retire les parts au PMP en vigueur (PMP inchangé), la cible reçoit ses "
			+ "parts à sa VL d'exécution, les gains sont recalculés sur chaque support")
	void av09Critere4Arbitrage() {
		versement(UC, "100", "20.00", "2000.00", VEILLE);
		mouvement(Type.ARBITRAGE, Sens.VENTE, UC, "50", "30.00", "1500.00", JOUR);
		mouvement(Type.ARBITRAGE, Sens.ACHAT, UC2, "100", "15.00", "1500.00", JOUR);
		ordres.vl(UC, JOUR, "30.00");
		ordres.vl(UC2, JOUR, "15.00");

		assertThat(ligne(UC).nombreParts()).isEqualByComparingTo("50");
		assertThat(ligne(UC).prixMoyen()).isEqualByComparingTo("20.00");
		assertThat(ligne(UC).sommeInvestie()).isEqualByComparingTo("1000.00");
		assertThat(ligne(UC).gain()).isEqualByComparingTo("500.00");
		assertThat(ligne(UC2).nombreParts()).isEqualByComparingTo("100");
		assertThat(ligne(UC2).prixMoyen()).isEqualByComparingTo("15.00");
		assertThat(ligne(UC2).gain()).isEqualByComparingTo("0.00");
	}

	@Test
	@DisplayName("AV-09 critère 5 et PER-10 critère 5 : le fonds en euros affiche son montant, sans variation ni gain du "
			+ "jour (taux et crédit des intérêts : paramètres affichés par l'écran)")
	void fondsEurosSansVariation() {
		versement(FE, null, null, "3000.00", VEILLE);

		LigneSupport fonds = ligne(FE);
		assertThat(fonds.fondsEuros()).isTrue();
		assertThat(fonds.nom()).isEqualTo("Fonds en euros");
		assertThat(fonds.valeurActuelle()).isEqualByComparingTo("3000.00");
		assertThat(fonds.variationPct()).isNull();
		assertThat(fonds.gainDuJour()).isNull();
		assertThat(fonds.nombreParts()).isNull();
	}

	@Test
	@DisplayName("AV-09 critère 6, PER-10 critère 1 et AV-09 critère 9 : 3 000 € en fonds en euros et 2 000 € en UC → 60 % "
			+ "et 40 %, total = fonds en euros + valeurs actuelles des UC")
	void repartitionEtTotal() {
		versement(FE, null, null, "3000.00", VEILLE);
		versement(UC, "100", "20.00", "2000.00", VEILLE);
		ordres.vl(UC, VEILLE, "20.00");

		Detail detail = detail();
		assertThat(detail.supports()).extracting(LigneSupport::codeSupport).containsExactly(FE, UC);
		assertThat(ligne(FE).partPct()).isEqualByComparingTo("60.00");
		assertThat(ligne(UC).partPct()).isEqualByComparingTo("40.00");
		assertThat(detail.total()).isEqualByComparingTo("5000.00");
		assertThat(detail.sommeInvestie()).isEqualByComparingTo("5000.00");
	}

	@Test
	@DisplayName("PER-10 critère 4 : une cliente sans UC → 100 % sur le fonds en euros")
	void per10SansUc() {
		contrat(Produit.PER, ModeGestion.LIBRE);
		versement(FE, null, null, "1500.00", VEILLE);

		assertThat(detail().supports()).singleElement()
				.satisfies(l -> assertThat(l.partPct()).isEqualByComparingTo("100.00"));
	}

	@Test
	@DisplayName("AV-09 critère 7 et PER-10 critère 3 : une UC sans cours du jour → dernier cours connu, avec sa date")
	void sansCoursDuJour() {
		versement(UC, "10", "100.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "100.00");

		assertThat(ligne(UC).valeurLiquidative()).isEqualByComparingTo("100.00");
		assertThat(ligne(UC).dateVl()).isEqualTo(VEILLE);
		// PO 02/12/2026 : la valeur de l'épargne est datée de la VL la plus récente utilisée, pas de la date métier.
		assertThat(detail().dateValorisation()).isEqualTo(VEILLE);
	}

	@Test
	@DisplayName("PO 02/12/2026 : « Valeur de mon épargne au » date de la VL la plus récente ; une ligne plus ancienne "
			+ "garde sa propre date")
	void dateDeValorisationLaPlusRecente() {
		LocalDate avantVeille = VEILLE.minusDays(1);
		versement(UC, "10", "100.00", "1000.00", avantVeille);
		versement(UC2, "10", "50.00", "500.00", avantVeille);
		ordres.vl(UC, VEILLE, "101.00");
		ordres.vl(UC2, avantVeille, "50.00");
		ordres.heure(JOUR.plusDays(1), 9);

		assertThat(detail().dateValorisation()).isEqualTo(VEILLE);
		assertThat(ligne(UC).dateVl()).isEqualTo(VEILLE);
		assertThat(ligne(UC2).dateVl()).isEqualTo(avantVeille);
		assertThat(suivi.valorisations("jeton")).singleElement()
				.satisfies(v -> assertThat(v.dateValorisation()).isEqualTo(VEILLE));
	}

	@Test
	@DisplayName("PO 02/12/2026 : fonds en euros seul (aucune VL) → valeur datée de la date métier")
	void dateDeValorisationFondsEurosSeul() {
		versement(FE, null, null, "1500.00", VEILLE);

		assertThat(detail().dateValorisation()).isEqualTo(JOUR);
	}

	@Test
	@DisplayName("Aucune VL connue pour une UC détenue : la valeur reste la somme investie, sans gain ni variation")
	void sansAucuneVl() {
		versement(UC, "10", "100.00", "1000.00", VEILLE);

		assertThat(ligne(UC).valeurActuelle()).isEqualByComparingTo("1000.00");
		assertThat(ligne(UC).valeurLiquidative()).isNull();
		assertThat(ligne(UC).gain()).isNull();
		assertThat(detail().total()).isEqualByComparingTo("1000.00");
	}

	@Test
	@DisplayName("PER-10 critère 2 et S3 : la VL passe de 100 € à 101 € → gain du jour et gain latent en euros et en %")
	void per10GainJournalier() {
		contrat(Produit.PER, ModeGestion.LIBRE);
		versement(UC, "10", "100.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "100.00");
		ordres.vl(UC, JOUR, "101.00");

		assertThat(ligne(UC).gainDuJour()).isEqualByComparingTo("10.00");
		assertThat(ligne(UC).variationPct()).isEqualByComparingTo("1.00");
		assertThat(ligne(UC).gain()).isEqualByComparingTo("10.00");
		assertThat(ligne(UC).gainPct()).isEqualByComparingTo("1.00");
	}

	@Test
	@DisplayName("AV-09 critère 8 et PER-10 critère 8 : une UC retirée du catalogue reste affichée avec sa dernière VL, sa "
			+ "date et la mention « retiré du catalogue »")
	void supportRetire() {
		versement(UC, "10", "100.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "98.00");
		ordres.retirer(UC);

		assertThat(ligne(UC).retire()).isTrue();
		assertThat(ligne(UC).valeurLiquidative()).isEqualByComparingTo("98.00");
		assertThat(ligne(UC).dateVl()).isEqualTo(VEILLE);
		assertThat(ligne(UC).valeurActuelle()).isEqualByComparingTo("980.00");
	}

	@Test
	@DisplayName("AV-09 critère 11, S8 et versement initial : 3 versements → listés par date, avec montant et support ; "
			+ "une ligne par support ; ni rachat, ni arbitrage, ni mouvement annulé")
	void historiqueDesVersements() {
		versement(FE, null, null, "1000.00", LocalDate.of(2026, 11, 28));
		versement(UC, "10", "100.00", "1000.00", LocalDate.of(2026, 11, 28));
		versement(UC, "5", "100.00", "500.00", VEILLE);
		versement(FE, null, null, "250.00", JOUR);
		mouvement(Type.RACHAT, Sens.VENTE, UC, "1", "100.00", "100.00", JOUR);
		ordres.vl(UC, VEILLE, "100.00");

		assertThat(detail().versements())
				.extracting(v -> v.date() + " " + v.support() + " " + v.montant().toPlainString())
				.containsExactly("2026-11-28 Fonds en euros 1000.00", "2026-11-28 Support " + UC + " 1000.00",
						"2026-12-01 Support " + UC + " 500.00", "2026-12-02 Fonds en euros 250.00");
	}

	@Test
	@DisplayName("PO 02/12/2026 : position de test (reprise) sans mouvement « versement » → aucun versement listé "
			+ "(« Aucun versement pour le moment »), mais l'épargne est valorisée")
	void repriseDeTestSansVersement() {
		mouvement(Type.REPRISE_TEST, Sens.ACHAT, UC, "10", "100.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "100.00");

		assertThat(detail().versements()).isEmpty();
		assertThat(detail().total()).isEqualByComparingTo("1000.00");
	}

	@Test
	@DisplayName("V9 (PO 02/12/2026) : un versement rejeté est listé avec son motif, « remboursé » une fois le compte "
			+ "courant recrédité ; hors en cours, hors total")
	void versementRejete() {
		Ordre rembourse = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "300");
		Ordre nonRembourse = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC2, "100");
		ordres.suivi.rejeter(rembourse.getId(), "Support suspendu");
		ordres.suivi.rejeter(nonRembourse.getId(), "Support retiré du catalogue");
		when(remboursements.rembourses(CONTRAT)).thenReturn(Set.of(rembourse.getId()));

		Detail detail = detail();

		assertThat(detail.versementsRejetes()).extracting(v -> v.support() + " " + v.montant().toPlainString() + " "
				+ v.motif() + " " + v.rembourse())
				.containsExactly("Support " + UC + " 300.00 Support suspendu true",
						"Support " + UC2 + " 100.00 Support retiré du catalogue false");
		assertThat(detail.versementsEnCours()).isEmpty();
		assertThat(detail.total()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("PO 03/12/2026 : versement libre encaissé le 30/11 (date de sa fiche) et initial signé le 29/11 (date "
			+ "de la souscription), tous deux investis le 02/12 : chaque date lue à sa source, avant la date de l'ordre ; "
			+ "versement en cours : sa date d'encaissement aussi")
	void dateLueASaSource() {
		ordres.heure(VEILLE, 16);
		Ordre libre = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "300");
		Ordre initial = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC2, "500");
		Ordre enCours = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC2, "100");
		ordres.heure(JOUR, 15);
		UUID evtLibre = UUID.randomUUID();
		UUID evtInitial = UUID.randomUUID();
		ordres.registre.enregistrerOrdreExecute(evtLibre, JOUR, new Operation(CONTRAT, UC, Type.VERSEMENT, Sens.ACHAT,
				new BigDecimal("12"), new BigDecimal("25.00"), new BigDecimal("300.00"), JOUR));
		ordres.registre.enregistrerOrdreExecute(evtInitial, JOUR, new Operation(CONTRAT, UC2, Type.VERSEMENT,
				Sens.ACHAT, new BigDecimal("10"), new BigDecimal("50.00"), new BigDecimal("500.00"), JOUR));
		ordres.vl(UC, JOUR, "25.00");
		ordres.vl(UC2, JOUR, "50.00");
		when(executions.ordresDesEvenements(any()))
				.thenReturn(Map.of(evtLibre, libre.getId(), evtInitial, initial.getId()));
		LocalDate le30 = LocalDate.of(2026, 11, 30);
		LocalDate le29 = LocalDate.of(2026, 11, 29);
		when(libres.parOrdre(CONTRAT)).thenReturn(Map.of(libre.getId(), le30, enCours.getId(), le30));
		when(ordres.contratsSouscrits.encaissementDuPremierVersement(CONTRAT, initial.getId()))
				.thenReturn(Optional.of(le29));
		when(ordres.contratsSouscrits.encaissementDuPremierVersement(CONTRAT, libre.getId()))
				.thenReturn(Optional.empty());

		Detail detail = detail();

		assertThat(detail.versements()).extracting(SuiviEpargne.Versement::codeSupport,
				SuiviEpargne.Versement::verseLe, SuiviEpargne.Versement::date)
				.containsExactlyInAnyOrder(tuple(UC, le30, JOUR),
						tuple(UC2, le29, JOUR));
		assertThat(detail.versementsEnCours()).filteredOn(v -> v.id().equals(enCours.getId())).singleElement()
				.satisfies(v -> assertThat(v.verseLe()).isEqualTo(le30));
	}

	@Test
	@DisplayName("PO 04/12/2026 : dernier recours, ni versement libre ni souscription : date de l'ordre ; versement "
			+ "encaissé le 01/12 et investi le lendemain → deux dates différentes ; reprise de test sans ordre d'origine "
			+ "→ seule la date d'investissement")
	void dateDuVersementEtDateDInvestissement() {
		ordres.heure(VEILLE, 16);
		Ordre ordre = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "300");
		ordres.heure(JOUR, 15);
		UUID evenement = UUID.randomUUID();
		ordres.registre.enregistrerOrdreExecute(evenement, JOUR, new Operation(CONTRAT, UC, Type.VERSEMENT, Sens.ACHAT,
				new BigDecimal("12"), new BigDecimal("25.00"), new BigDecimal("300.00"), JOUR));
		versement(UC2, "10", "50.00", "500.00", VEILLE);
		ordres.vl(UC, JOUR, "25.00");
		ordres.vl(UC2, VEILLE, "50.00");
		when(executions.ordresDesEvenements(any())).thenReturn(Map.of(evenement, ordre.getId()));

		List<SuiviEpargne.Versement> versements = detail().versements();

		assertThat(versements).filteredOn(v -> v.codeSupport().equals(UC)).singleElement().satisfies(v -> {
			assertThat(v.verseLe()).isEqualTo(VEILLE);
			assertThat(v.date()).isEqualTo(JOUR);
		});
		assertThat(versements).filteredOn(v -> v.codeSupport().equals(UC2)).singleElement().satisfies(v -> {
			assertThat(v.verseLe()).isNull();
			assertThat(v.date()).isEqualTo(VEILLE);
		});
	}

	@Test
	@DisplayName("S7 : un versement demandé et pas encore exécuté est listé à part (montant, date demandée, date "
			+ "d'exécution prévue), hors total et hors somme investie")
	void versementEnCours() {
		versement(FE, null, null, "1000.00", VEILLE);
		ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "300");

		Detail detail = detail();
		assertThat(detail.versementsEnCours()).singleElement().satisfies(v -> {
			assertThat(v.montant()).isEqualByComparingTo("300.00");
			assertThat(v.codeSupport()).isEqualTo(UC);
			assertThat(v.demandeLe()).isNotNull();
			assertThat(v.dateExecutionPrevue()).isNotNull();
		});
		assertThat(detail.total()).isEqualByComparingTo("1000.00");
		assertThat(detail.sommeInvestie()).isEqualByComparingTo("1000.00");
	}

	@Test
	@DisplayName("CU-544 scénario 5 : « Rééquilibrage en cours » avec la date du plus ancien ordre d'arbitrage demandé ou "
			+ "en cours (vente faite, achat à venir) ; un versement en attente ne compte pas ; plus rien une fois les "
			+ "ordres exécutés, rejetés ou annulés")
	void reequilibrageEnCours() {
		versement(UC, "40", "25.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "25.00");
		ordres.vl(UC, JOUR, "25.00");
		ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "300");
		assertThat(detail().reequilibrageDemandeLe()).isNull();

		ordres.heure(JOUR, 10);
		Ordre vente = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, FE, "500");
		ordres.heure(JOUR, 15);
		Ordre autre = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, UC2, "100");

		assertThat(detail().reequilibrageDemandeLe()).isAtSameInstantAs(vente.getDemandeLe())
				.satisfies(d -> assertThat(d.getHour()).isEqualTo(10));
		ReflectionTestUtils.setField(vente, "statut", StatutOrdre.EN_COURS);
		assertThat(detail().reequilibrageDemandeLe()).isAtSameInstantAs(vente.getDemandeLe());

		ReflectionTestUtils.setField(vente, "statut", StatutOrdre.EXECUTE);
		ReflectionTestUtils.setField(autre, "statut", StatutOrdre.REJETE);
		assertThat(detail().reequilibrageDemandeLe()).isNull();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("AV-08 / PER-12 critère 14 : un arbitrage demandé par la cliente n'affiche pas « Rééquilibrage en "
			+ "cours » ; il apparaît dans « Mes arbitrages » ; un arbitrage du rééquilibrage reste signalé")
	void arbitrageDeLaClientePasUnReequilibrage(Produit produit) {
		contrat(produit, ModeGestion.LIBRE);
		versement(UC, "40", "25.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "25.00");
		Ordre cliente = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, FE, "500");
		ArbitrageSuivi ligne = new ArbitrageSuivi(cliente.getId(), UC, "Support " + UC, FE, "Fonds en euros",
				new BigDecimal("500.00"), true, "demandé", cliente.getDemandeLe(), cliente.getDateExecutionPrevue(), null,
				null, false, false);
		when(arbitrages.idsDuContrat(CONTRAT)).thenReturn(Set.of(cliente.getId()));
		when(arbitrages.duContrat(CONTRAT)).thenReturn(List.of(ligne));

		assertThat(detail().reequilibrageDemandeLe()).isNull();
		assertThat(detail().arbitrages()).containsExactly(ligne);

		Ordre reequilibrage = ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, UC, FE, "100");
		assertThat(detail().reequilibrageDemandeLe()).isAtSameInstantAs(reequilibrage.getDemandeLe());
	}

	@Test
	@DisplayName("PO : un contrat sans aucun versement exécuté → total 0 €, versements en cours affichés")
	void sansVersementExecute() {
		ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, FE, "500");

		Detail detail = detail();
		assertThat(detail.total()).isEqualByComparingTo("0.00");
		assertThat(detail.supports()).isEmpty();
		assertThat(detail.versements()).isEmpty();
		assertThat(detail.versementsEnCours()).hasSize(1);
		assertThat(suivi.valorisations("jeton")).singleElement()
				.satisfies(v -> assertThat(v.total()).isEqualByComparingTo("0.00"));
	}

	@Test
	@DisplayName("PO (sécurité) : un contrat d'une autre cliente, ou inconnu → refus")
	void contratDUneAutreCliente() {
		assertThatThrownBy(() -> suivi.detail("jeton", "AV-AUTRE")).isInstanceOf(ContratRefuse.class);
	}

	@Test
	@DisplayName("PO (lecture seule) : consulter le suivi n'écrit aucun mouvement ni aucun ordre")
	void lectureSeule() {
		versement(UC, "10", "100.00", "1000.00", VEILLE);
		ordres.vl(UC, VEILLE, "100.00");
		int mouvements = ordres.registreEnMemoire.taille();

		detail();
		suivi.valorisations("jeton");

		assertThat(ordres.registreEnMemoire.taille()).isEqualTo(mouvements);
		assertThat(ordres.service.derniers()).isEmpty();
	}

	@Test
	@DisplayName("S10 / valorisations : valeur de chaque contrat de la cliente, à la date de sa VL la plus récente")
	void valorisations() {
		versement(UC, "10", "100.00", "1000.00", VEILLE);
		ordres.vl(UC, JOUR, "110.00");

		assertThat(suivi.valorisation(gestion.contrats("jeton").get(0))).as("CU-709 : même valeur lue seule")
				.isEqualTo(suivi.valorisations("jeton").get(0));
		assertThat(suivi.valorisations("jeton")).singleElement().satisfies(v -> {
			assertThat(v.numeroContrat()).isEqualTo(CONTRAT);
			assertThat(v.produit()).isEqualTo(Produit.AV);
			assertThat(v.total()).isEqualByComparingTo("1100.00");
			assertThat(v.dateValorisation()).isEqualTo(JOUR);
		});
	}

	private TauxContrat ligneTaux(TypeFrais type, String pct) {
		TauxContrat ligne = mock(TauxContrat.class);
		when(ligne.getTypeFrais()).thenReturn(type);
		when(ligne.getTauxPct()).thenReturn(pct == null ? null : new BigDecimal(pct));
		return ligne;
	}

	private void tauxDuContrat() {
		List<TauxContrat> lignes = List.of(ligneTaux(TypeFrais.UNITES_DE_COMPTE, "0.65"),
				ligneTaux(TypeFrais.FONDS_EUROS, null), ligneTaux(TypeFrais.GESTION_PILOTEE, "0.20"),
				ligneTaux(TypeFrais.MANDAT, "1.50"));
		doReturn(lignes).when(taux).lire(CONTRAT);
	}

	@Test
	@DisplayName("S6 : taux de frais du contrat (CU-529) selon le mode ; fonds en euros AV non renseigné → pas de ligne ; "
			+ "contrat sans taux → aucune ligne")
	void s6Frais() {
		assertThat(detail().frais()).isEmpty();

		tauxDuContrat();
		assertThat(detail().frais()).extracting(f -> f.type() + " " + f.tauxPct())
				.containsExactly("UNITES_DE_COMPTE 0.65");
		contrat(Produit.AV, ModeGestion.PILOTEE);
		assertThat(detail().frais()).extracting(f -> f.type() + " " + f.tauxPct())
				.containsExactly("UNITES_DE_COMPTE 0.65", "GESTION_PILOTEE 0.20");
		contrat(Produit.AV, ModeGestion.MANDAT);
		assertThat(detail().frais()).extracting(f -> f.type() + " " + f.tauxPct()).containsExactly("MANDAT 1.50");
	}


	@Test
	@DisplayName("CU-538 : 120 parts à 25,00 € puis 40 parts à 27,50 € → prix moyen 25,63 € à l'écran (25,625 exact), "
			+ "somme investie 4 100,00 € et non 160 × 25,63 = 4 100,80 € ; gain exact au cours de 27,50 €")
	void cu538PrixMoyenExactDansLaSommeInvestie() {
		versement(UC, "120", "25.00", "3000.00", VEILLE);
		versement(UC, "40", "27.50", "1100.00", JOUR);
		ordres.vl(UC, VEILLE, "25.00");
		ordres.vl(UC, JOUR, "27.50");

		LigneSupport uc = ligne(UC);
		assertThat(uc.nombreParts()).isEqualByComparingTo("160");
		assertThat(uc.prixMoyen()).isEqualTo(new BigDecimal("25.63"));
		assertThat(uc.sommeInvestie()).isEqualTo(new BigDecimal("4100.00"));
		assertThat(uc.valeurActuelle()).isEqualByComparingTo("4400.00");
		assertThat(uc.gain()).isEqualByComparingTo("300.00");
		assertThat(detail().sommeInvestie()).isEqualTo(new BigDecimal("4100.00"));
	}

	@Test
	@DisplayName("CU-538 : contrat sans vente, versements à des VL qui ne tombent pas juste → somme investie égale aux "
			+ "montants versés, au centime près, support par support et au total")
	void cu538SansVenteSommeInvestieEgaleAuxVersements() {
		versement(UC, "10.112928", "296.65", "3000.00", VEILLE);
		versement(UC, "3.370976", "296.65", "1000.00", VEILLE);
		versement(UC, "1.124318", "296.47", "333.33", JOUR);
		versement(UC2, "8.365401", "119.54", "1000.00", VEILLE);
		versement(UC2, "0.104549", "255.00", "26.66", JOUR);
		versement(FE, null, null, "500.00", VEILLE);
		ordres.vl(UC, JOUR, "295.85");
		ordres.vl(UC2, JOUR, "119.73");

		assertThat(ligne(UC).sommeInvestie()).isEqualTo(new BigDecimal("4333.33"));
		assertThat(ligne(UC2).sommeInvestie()).isEqualTo(new BigDecimal("1026.66"));
		assertThat(ligne(FE).sommeInvestie()).isEqualTo(new BigDecimal("500.00"));
		assertThat(detail().sommeInvestie()).isEqualTo(new BigDecimal("5859.99"));
	}
}
