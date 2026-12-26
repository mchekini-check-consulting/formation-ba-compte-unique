package com.example.compteunique.simulateurper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.ParametresPublics;
import com.example.compteunique.catalogue.ParametresPublics.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.BaremesImpot;
import com.example.compteunique.fiscalite.BaremesImpot.Tranche;
import com.example.compteunique.fiscalite.FiscalitePer;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.GrilleHorizonPer;
import com.example.compteunique.gestion.ParametresGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.simulateurper.SimulateurPer.Demande;
import com.example.compteunique.simulateurper.SimulateurPer.Message;
import com.example.compteunique.simulateurper.SimulateurPer.Plafond;
import com.example.compteunique.simulateurper.SimulateurPer.PlafondSaisi;
import com.example.compteunique.simulateurper.SimulateurPer.SimulationRefusee;
import com.example.compteunique.simulateurper.SimulateurPer.TypeSortie;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TypeFrais;

// CU-555 (PER-27), CU-556 (PER-28) et CU-557 (PER-29) : critères d'acceptation du simulateur PER, valeurs lues dans
// les paramètres. Date métier : 17/12/2026, la première année ne compte que décembre.
class SimulateurPerTest {

	static final FiscalitePer.Valeurs FISCALITE = new FiscalitePer.Valeurs(LocalDate.of(2026, 1, 1),
			"2023=43992;2024=46368;2025=47100;2026=48060", "2000=3;2026=5", new BigDecimal("10.00"), new BigDecimal("8"),
			70, new BigDecimal("12.80"), new BigDecimal("18.60"), new BigDecimal("10.00"), "0=70;50=50;60=40;70=30");

	static final ParametresSimulateurPer.Valeurs HYPOTHESES = new ParametresSimulateurPer.Valeurs(
			LocalDate.of(2026, 1, 1), new BigDecimal("3.00"), new BigDecimal("4.00"), new BigDecimal("5.00"),
			new BigDecimal("4.00"), "60=3.6;62=3.8;64=4.0;66=4.3;68=4.6;70=5.0;75=5.9", 18, 75, 62, 75, 64,
			new BigDecimal("10000000"), new BigDecimal("8.00"), new BigDecimal("5.00"), new BigDecimal("5.00"), false);

	/** Barème 2025 (revenus) : 0 / 11 % dès 11 601 € / 30 % dès 29 580 € / 41 % dès 84 578 € / 45 % dès 181 918 €. */
	static final List<Tranche> BAREME = List.of(new Tranche(0, 0), new Tranche(11601, 11), new Tranche(29580, 30),
			new Tranche(84578, 41), new Tranche(181918, 45));

	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final ParametresSimulateurPer parametres = mock(ParametresSimulateurPer.class);
	private final FiscalitePer fiscalite = mock(FiscalitePer.class);
	private final BaremesImpot baremes = mock(BaremesImpot.class);
	private final ParametresTarifaires tarifs = mock(ParametresTarifaires.class);
	private final ParametresGestion gestion = mock(ParametresGestion.class);
	private final ParametresPublics publics = mock(ParametresPublics.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final SimulateurPer simulateur = new SimulateurPer(fonctionnalites, parametres, fiscalite, baremes, tarifs,
			gestion, publics, dateMetier);

	@BeforeEach
	void contexte() {
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurPer.INTERRUPTEUR, true));
		when(parametres.enVigueur()).thenReturn(HYPOTHESES);
		when(fiscalite.enVigueur()).thenReturn(FISCALITE);
		when(baremes.annees()).thenReturn(List.of(new BaremesImpot.Annee(2025, BAREME)));
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 17));
		when(tarifs.taux(Produit.PER, TypeFrais.UNITES_DE_COMPTE)).thenReturn(new BigDecimal("0.50"));
		when(tarifs.taux(Produit.PER, TypeFrais.FONDS_EUROS)).thenReturn(new BigDecimal("0.65"));
		when(tarifs.taux(Produit.PER, TypeFrais.GESTION_PILOTEE)).thenReturn(new BigDecimal("0.20"));
		List<GrilleHorizonPer> grille = List.of(
				ligne(ProfilGestion.PRUDENT, 0, "90", "75"), ligne(ProfilGestion.PRUDENT, 2, "70", "75"),
				ligne(ProfilGestion.PRUDENT, 5, "50", "75"), ligne(ProfilGestion.PRUDENT, 10, "30", "75"),
				ligne(ProfilGestion.EQUILIBRE, 0, "80", "50"), ligne(ProfilGestion.EQUILIBRE, 2, "60", "50"),
				ligne(ProfilGestion.EQUILIBRE, 5, "40", "50"), ligne(ProfilGestion.EQUILIBRE, 10, "20", "50"),
				ligne(ProfilGestion.DYNAMIQUE, 0, "70", "25"), ligne(ProfilGestion.DYNAMIQUE, 2, "50", "25"),
				ligne(ProfilGestion.DYNAMIQUE, 5, "25", "25"), ligne(ProfilGestion.DYNAMIQUE, 10, "10", "25"));
		when(gestion.grille()).thenReturn(grille);
		Map<String, String> mentions = Map.of("estimation-non-contractuelle", "Estimation non contractuelle.",
				"epargne-bloquee-per", "Épargne bloquée.", "gains-per", "hors sujet");
		Map<Produit, BigDecimal> fraisEntree = new HashMap<>();
		fraisEntree.put(Produit.PER, BigDecimal.ZERO);
		when(publics.lire()).thenReturn(new ParametresPublics.Vue(Map.of(), null,
				new FondsEuros(new BigDecimal("2.50"), LocalDate.of(2026, 1, 1), null, null), Map.of(), fraisEntree,
				mentions, Map.of()));
	}

	private static GrilleHorizonPer ligne(ProfilGestion profil, int anneesMin, String faibleRisque, String fonds) {
		GrilleHorizonPer g = mock(GrilleHorizonPer.class);
		when(g.getProfil()).thenReturn(profil);
		when(g.getAnneesMin()).thenReturn(anneesMin);
		when(g.getPartMinFaibleRisquePct()).thenReturn(new BigDecimal(faibleRisque));
		when(g.getPartFondsEurosPct()).thenReturn(new BigDecimal(fonds));
		return g;
	}

	/** Saisie de base : 40 ans, départ à 64 ans, plafond non détaillé, gestion libre 100 % fonds en euros. */
	private record Saisie(int ageActuel, int ageDepart, String initial, String mensuel, String plafond, int tmi,
			Boolean detailles, List<PlafondSaisi> reports, String revenuPro, boolean conjoint, String plafondConjoint,
			Integer ageConjoint, boolean precis, String revenu, ProfilGestion profil, String rendementUc,
			TypeSortie sortie, String partCapital) {

		static Saisie de(String initial, String plafond, int tmi) {
			return new Saisie(40, 64, initial, null, plafond, tmi, false, null, null, false, null, null, false, null,
					null, "4", TypeSortie.CAPITAL, null);
		}

		Saisie ages(int actuel, int depart) {
			return new Saisie(actuel, depart, initial, mensuel, plafond, tmi, detailles, reports, revenuPro, conjoint,
					plafondConjoint, ageConjoint, precis, revenu, profil, rendementUc, sortie, partCapital);
		}

		Saisie mensuel(String montant) {
			return new Saisie(ageActuel, ageDepart, initial, montant, plafond, tmi, detailles, reports, revenuPro,
					conjoint, plafondConjoint, ageConjoint, precis, revenu, profil, rendementUc, sortie, partCapital);
		}

		Saisie reports(List<PlafondSaisi> liste) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, true, liste, revenuPro, conjoint,
					plafondConjoint, ageConjoint, precis, revenu, profil, rendementUc, sortie, partCapital);
		}

		Saisie revenuPro(String montant) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, detailles, reports, montant,
					conjoint, plafondConjoint, ageConjoint, precis, revenu, profil, rendementUc, sortie, partCapital);
		}

		Saisie conjoint(String montant, int age) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, detailles, reports, revenuPro, true,
					montant, age, precis, revenu, profil, rendementUc, sortie, partCapital);
		}

		Saisie precis(String revenuImposable) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, detailles, reports, revenuPro,
					conjoint, plafondConjoint, ageConjoint, true, revenuImposable, profil, rendementUc, sortie,
					partCapital);
		}

		Saisie profil(ProfilGestion p) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, detailles, reports, revenuPro,
					conjoint, plafondConjoint, ageConjoint, precis, revenu, p, rendementUc, sortie, partCapital);
		}

		Saisie rendementUc(String r) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, detailles, reports, revenuPro,
					conjoint, plafondConjoint, ageConjoint, precis, revenu, profil, r, sortie, partCapital);
		}

		Saisie sortie(TypeSortie type, String part) {
			return new Saisie(ageActuel, ageDepart, initial, mensuel, plafond, tmi, detailles, reports, revenuPro,
					conjoint, plafondConjoint, ageConjoint, precis, revenu, profil, rendementUc, type, part);
		}

		Demande demande() {
			return new Demande(ageActuel, ageDepart, decimal(initial), decimal(mensuel), null, decimal(plafond),
					detailles, reports, decimal(revenuPro), conjoint, decimal(plafondConjoint), ageConjoint, tmi, precis,
					decimal(revenu), precis ? BigDecimal.ONE : null, profil, profil == null ? new BigDecimal("100") : null,
					new BigDecimal("2.50"), new BigDecimal(rendementUc), new BigDecimal("0.65"), new BigDecimal("0.50"),
					BigDecimal.ZERO, sortie, decimal(partCapital), 11);
		}

		private static BigDecimal decimal(String valeur) {
			return valeur == null ? null : new BigDecimal(valeur);
		}
	}

	private SimulateurPer.Resultat simuler(Demande d) {
		return simulateur.simuler(d).avecVosValeurs();
	}

	/** Même saisie avec d'autres frais (gestion partout, versement) et un versement annuel. */
	private static Demande avecFrais(Demande d, String gestion, String versement, String annuel) {
		return new Demande(d.ageActuel(), d.ageDepart(), d.versementInitial(), d.versementMensuel(),
				new BigDecimal(annuel), d.plafondAnnee(), d.plafondsDetailles(), d.reports(), d.revenuProfessionnel(),
				d.utiliserPlafondConjoint(), d.plafondConjoint(), d.ageConjoint(), d.tmi(), d.modePrecis(),
				d.revenuImposable(), d.parts(), d.profil(), d.partFondsEurosPct(), d.rendementFondsEurosPct(),
				d.rendementUcPct(), new BigDecimal(gestion), new BigDecimal(gestion), new BigDecimal(versement),
				d.sortie(), d.partCapitalPct(), d.tmiRetraite());
	}

	private static List<String> codes(SimulateurPer.Resultat r) {
		return r.messages().stream().map(Message::code).toList();
	}

	@Test
	@DisplayName("PER-27 sc. 1 : 5 000 € sous un plafond de 6 000 €, TMI 30 % → économie 1 500 €, effort réel 3 500 €")
	void versementSousLePlafond() {
		var r = simuler(Saisie.de("5000", "6000", 30).demande());

		assertThat(r.versementsCumules()).isEqualByComparingTo("5000");
		assertThat(r.versementsDeduits()).isEqualByComparingTo("5000");
		assertThat(r.economiesImpot()).isEqualByComparingTo("1500");
		assertThat(r.effortReel()).isEqualByComparingTo("3500");
		assertThat(r.annees()).hasSize(24);
		assertThat(r.annees().getFirst().annee()).isEqualTo(2026);
	}

	@Test
	@DisplayName("PER-27 sc. 2 : 8 000 € pour un plafond de 6 000 € → 6 000 € déduits, 2 000 € non déduits, 1 800 €")
	void versementAuDelaDuPlafond() {
		var r = simuler(Saisie.de("8000", "6000", 30).demande());

		assertThat(r.versementsDeduits()).isEqualByComparingTo("6000");
		assertThat(r.versementsNonDeduits()).isEqualByComparingTo("2000");
		assertThat(r.economiesImpot()).isEqualByComparingTo("1800");
		assertThat(codes(r)).contains("PLAFOND_DEPASSE");
	}

	@Test
	@DisplayName("PER-27 sc. 3 : à partir du 70e anniversaire, versements non déduits et sans économie, avec un message")
	void soixanteDixAns() {
		var r = simuler(Saisie.de("0", "4710", 30).ages(68, 72).mensuel("100").demande());

		assertThat(r.annees()).extracting(SimulateurPer.Annee::age).containsExactly(68, 69, 70, 71);
		var a70 = r.annees().get(2);
		assertThat(a70.verse()).isEqualByComparingTo("1200");
		assertThat(a70.deduit()).isEqualByComparingTo("0");
		assertThat(a70.nonDeduit()).isEqualByComparingTo("1200");
		assertThat(a70.economie()).isEqualByComparingTo("0");
		assertThat(r.annees().get(1).deduit()).as("69 ans : encore déduit").isEqualByComparingTo("1200");
		assertThat(codes(r)).contains("AGE_LIMITE").doesNotContain("PLAFOND_DEPASSE");
	}

	@Test
	@DisplayName("PER-27 sc. 4 : équilibré, départ dans 20 ans → part sécurisée de la grille, 50 % puis 60 % puis 80 %")
	void securisationProgressive() {
		var r = simuler(Saisie.de("10000", "4710", 30).ages(44, 64).profil(ProfilGestion.EQUILIBRE)
				.demande());

		assertThat(r.annees()).hasSize(20);
		assertThat(r.annees().getFirst().partFondsEurosPct()).isEqualByComparingTo("50");
		assertThat(r.annees().getFirst().palier()).isEqualTo(10);
		assertThat(r.annees().get(17).partFondsEurosPct()).as("2 ans avant").isEqualByComparingTo("60");
		assertThat(r.annees().get(17).palier()).isEqualTo(2);
		assertThat(r.annees().getLast().partFondsEurosPct()).as("dernière année").isEqualByComparingTo("80");
		assertThat(r.annees().getLast().palier()).isEqualTo(0);
	}

	@Test
	@DisplayName("PER-27 sc. 5 : TMI à 0 % → économie 0 € et message")
	void tmiZero() {
		var r = simuler(Saisie.de("5000", "6000", 0).demande());

		assertThat(r.economiesImpot()).isEqualByComparingTo("0");
		assertThat(codes(r)).contains("TMI_ZERO");
	}

	@Test
	@DisplayName("PER-27 sc. 6 : départ ≤ âge actuel ou rendement de 10 % → message sous le champ, aucun résultat")
	void horsLimites() {
		assertThatThrownBy(() -> simulateur.simuler(Saisie.de("5000", "6000", 30).ages(64, 64).rendementUc("10")
				.demande()))
				.isInstanceOfSatisfying(SimulationRefusee.class, e -> assertThat(e.getChamps())
						.containsEntry("ageDepart", "L'âge de départ doit être supérieur à votre âge actuel.")
						.containsEntry("rendementUcPct", "Le rendement doit être compris entre 0 et 8 %."));
	}

	@Test
	@DisplayName("Limites : âges, versements, TMI absente du barème, aucun versement")
	void autresLimites() {
		var d = Saisie.de("0", "-1", 12).ages(17, 80).demande();
		assertThatThrownBy(() -> simulateur.simuler(d)).isInstanceOfSatisfying(SimulationRefusee.class,
				e -> assertThat(e.getChamps()).containsKeys("ageActuel", "ageDepart", "versementInitial", "plafondAnnee",
						"tmi"));
		var trop = Saisie.de("10000001", "0", 30).demande();
		assertThatThrownBy(() -> simulateur.simuler(trop)).isInstanceOfSatisfying(SimulationRefusee.class,
				e -> assertThat(e.getChamps()).containsEntry("versementInitial",
						"Le versement initial ne doit pas dépasser 10 000 000 €."));
	}

	@Test
	@DisplayName("PER-28 sc. 1 : mode précis, 1 part, 40 000 €, 5 000 € versés → économie 1 500 € (tranche à 30 %)")
	void modePrecisUneTranche() {
		var r = simuler(Saisie.de("5000", "6000", 30).precis("40000").demande());

		assertThat(r.economiesImpot()).isEqualByComparingTo("1500");
		// Recette 17/12/2026 : impôt avant et après le versement de la première année, écart = économie.
		assertThat(r.impotPremiereAnnee().impotAvant()).isEqualByComparingTo(SimulateurPer.arrondi(FiscalitePer.impotBareme(40000, 1, BAREME)));
		assertThat(r.impotPremiereAnnee().impotAvant().subtract(r.impotPremiereAnnee().impotApres())).isEqualByComparingTo("1500");
		assertThat(simuler(Saisie.de("5000", "6000", 30).demande()).impotPremiereAnnee()).isNull();
	}

	@Test
	@DisplayName("PER-28 sc. 2 : à cheval sur deux tranches → impôt avant − impôt après, moins de 1 500 €")
	void modePrecisDeuxTranches() {
		var r = simuler(Saisie.de("5000", "6000", 30).precis("30000").demande());

		double attendu = FiscalitePer.impotBareme(30000, 1, BAREME) - FiscalitePer.impotBareme(25000, 1, BAREME);
		assertThat(r.economiesImpot()).isEqualByComparingTo(SimulateurPer.arrondi(attendu)).isLessThan(
				new BigDecimal("1500"));
		assertThat(r.economiesImpot()).isEqualByComparingTo("630");
	}

	private static final List<PlafondSaisi> REPORTS = List.of(new PlafondSaisi(2023, new BigDecimal("1000")),
			new PlafondSaisi(2024, new BigDecimal("2000")), new PlafondSaisi(2025, new BigDecimal("3000")));

	@Test
	@DisplayName("PER-28 sc. 3 : 7 000 € → 2026, puis 2023 et 2024 ; reste 1 000 € (2024, 2027) et 3 000 € (2025, 2028)")
	void ordreImputation() {
		var r = simuler(Saisie.de("7000", "5000", 30).reports(REPORTS).demande());

		assertThat(r.versementsDeduits()).isEqualByComparingTo("7000");
		assertThat(r.plafondsRestants()).containsExactly(new Plafond(2024, new BigDecimal("1000"), 2027),
				new Plafond(2025, new BigDecimal("3000"), 2028));
		assertThat(codes(r)).doesNotContain("PLAFOND_PERDU", "DETAILLER_PLAFONDS");
	}

	@Test
	@DisplayName("PER-28 sc. 4 : 3 000 € → alerte 1 000 € de plafond 2023 perdus, 2 000 € de 2026 jusqu'en 2031")
	void plafondPerdu() {
		var r = simuler(Saisie.de("3000", "5000", 30).reports(REPORTS).demande());

		assertThat(r.messages()).contains(new Message("PLAFOND_PERDU",
				"1 000 € de plafond 2023 seront perdus au 31/12/2026."));
		assertThat(r.plafondsRestants()).contains(new Plafond(2026, new BigDecimal("2000"), 2031));
	}

	@Test
	@DisplayName("PER-28 sc. 5 : conjoint de 70 ans → message, son plafond n'est pas utilisé")
	void conjointDeSoixanteDixAns() {
		var r = simuler(Saisie.de("8000", "6000", 30).conjoint("5000", 70).demande());

		assertThat(codes(r)).contains("CONJOINT_AGE_LIMITE");
		assertThat(r.versementsNonDeduits()).isEqualByComparingTo("2000");
		var jeune = simuler(Saisie.de("8000", "6000", 30).conjoint("5000", 69).demande());
		assertThat(jeune.versementsDeduits()).isEqualByComparingTo("8000");
	}

	@Test
	@DisplayName("PER-28 sc. 6 : revenu professionnel de 30 000 €, PASS 48 060 € → plafond 2027 de 4 806 €")
	void plafondCalcule() {
		assertThat(FISCALITE.plafond(2027, 30000.0)).isEqualTo(4806, within(0.001));
		assertThat(FISCALITE.plafond(2026, null)).as("minimum 2026 : 10 % du PASS 2025").isEqualTo(4710, within(0.001));
		assertThat(FISCALITE.plafond(2030, 1_000_000.0)).as("limité à 8 PASS (dernier connu)")
				.isEqualTo(38448, within(0.001));
	}

	@Test
	@DisplayName("Précision 1 : plafond total en un seul montant → cette année seulement ; ensuite revenu ou 10 % du PASS")
	void plafondTotalCetteAnneeSeulement() {
		var sansRevenu = simuler(Saisie.de("0", "20000", 30).mensuel("1000").demande());
		assertThat(sansRevenu.annees().getFirst().deduit()).isEqualByComparingTo("1000");
		assertThat(sansRevenu.annees().get(1).deduit()).as("2027 : 10 % du PASS 2026, pas le reste de 19 000 €")
				.isEqualByComparingTo("4806");

		var avecRevenu = simuler(Saisie.de("0", "20000", 30).mensuel("1000").revenuPro("100000").demande());
		assertThat(avecRevenu.annees().get(1).deduit()).isEqualByComparingTo("10000");

		var detaille = simuler(Saisie.de("0", "5000", 30).mensuel("1000").reports(List.of()).demande());
		assertThat(detaille.annees().get(1).deduit()).as("plafond 2026 détaillé : son reste de 4 000 € est reporté")
				.isEqualByComparingTo("8806");
	}

	@Test
	@DisplayName("Précisions 2 et 3 : plafonds non détaillés → lien, pas d'alerte ; reste de plafond 2026 → message")
	void messagesDesPlafonds() {
		var r = simuler(Saisie.de("1000", "6000", 30).demande());

		assertThat(r.messages()).contains(new Message("RESTE_ANNEE",
				"Il vous reste jusqu'au 31/12/2026 pour utiliser votre plafond 2026."));
		assertThat(codes(r)).contains("DETAILLER_PLAFONDS").doesNotContain("PLAFOND_PERDU");
	}

	@Test
	@DisplayName("PER-29 sc. 1 et 2 : capital net 58 220 € (déduits) et 63 720 € (non déduits)")
	void sortieEnCapital() {
		var deduits = projection(50000, 0, 70000, 0, 0);
		var s = SimulateurPer.sortie(deduits, TypeSortie.CAPITAL, 1, 0.11, 64, 0.04, FISCALITE, 120);
		assertThat(s.capital().impotVersements()).isEqualByComparingTo("5500");
		assertThat(s.capital().impotGains().add(s.capital().prelevementsGains())).isEqualByComparingTo("6280");
		assertThat(s.capital().capitalNet()).isEqualByComparingTo("58220");
		assertThat(s.capital().optionBareme()).as("gains au barème : 11 % + 18,6 %").isEqualByComparingTo("5920");
		assertThat(s.rente()).isNull();

		var nonDeduits = projection(0, 50000, 0, 70000, 0);
		var s2 = SimulateurPer.sortie(nonDeduits, TypeSortie.CAPITAL, 1, 0.11, 64, 0.04, FISCALITE, 120);
		assertThat(s2.capital().impotVersements()).isEqualByComparingTo("0");
		assertThat(s2.capital().capitalNet()).isEqualByComparingTo("63720");
	}

	@Test
	@DisplayName("PER-29 sc. 3 et 4 : rente de 4 000 €/an à 64 ans, TMI 11 % → 396 € / 298 € (déduits), 176 € (non déduits)")
	void sortieEnRente() {
		var s = SimulateurPer.sortie(projection(80000, 0, 100000, 0, 0), TypeSortie.RENTE, 0, 0.11, 64, 0.04,
				FISCALITE, 120);
		assertThat(s.rente().renteBrute()).isEqualByComparingTo("4000");
		assertThat(s.rente().impot()).isEqualByComparingTo("396");
		assertThat(s.rente().prelevementsSociaux()).isEqualByComparingTo("298");
		assertThat(s.rente().renteNette()).isEqualByComparingTo("3306");
		assertThat(s.capital()).isNull();

		var s2 = SimulateurPer.sortie(projection(0, 80000, 0, 100000, 0), TypeSortie.RENTE, 0, 0.11, 64, 0.04,
				FISCALITE, 120);
		assertThat(s2.rente().impot()).isEqualByComparingTo("176");
		assertThat(s2.rente().prelevementsSociaux()).isEqualByComparingTo("298");
	}

	@Test
	@DisplayName("PER-29 sc. 5 : 15 000 € d'économies − 5 500 € d'impôt sur les versements → gain fiscal réel 9 500 €")
	void bilan() {
		var s = SimulateurPer.sortie(projection(50000, 0, 70000, 0, 15000), TypeSortie.CAPITAL, 1, 0.11, 64, 0.04,
				FISCALITE, 120);
		assertThat(s.bilan().gainFiscalReel()).isEqualByComparingTo("9500");
	}

	@Test
	@DisplayName("PER-29 sc. 6 : sortie mixte à 40 % → 40 % en capital, 60 % converti en rente")
	void sortieMixte() {
		var s = SimulateurPer.sortie(projection(50000, 0, 100000, 0, 0), TypeSortie.MIXTE, 0.4, 0.11, 64, 0.04,
				FISCALITE, 120);
		assertThat(s.capital().montant()).isEqualByComparingTo("40000");
		assertThat(s.capital().impotVersements()).isEqualByComparingTo("2200");
		assertThat(s.rente().capitalConverti()).isEqualByComparingTo("60000");
		assertThat(s.rente().renteBrute()).isEqualByComparingTo("2400");
	}

	@Test
	@DisplayName("Recette 17/12 : sortie mixte à 40 % → gain fiscal réel = 40 % × 9 693 € − 1 422 € = 2 455 € ; rente seule → aucun")
	void gainFiscalReelALaProportionDuCapital() {
		var s = SimulateurPer.sortie(projection(32310, 390, 47634, 0, 9693), TypeSortie.MIXTE, 0.4, 0.11, 64, 0.04,
				FISCALITE, 120);
		assertThat(s.bilan().economies()).isEqualByComparingTo("9693");
		assertThat(s.bilan().economiesPartCapital()).isEqualByComparingTo("3877");
		assertThat(s.bilan().impotVersements()).isEqualByComparingTo("1422");
		assertThat(s.bilan().gainFiscalReel()).isEqualByComparingTo("2455");

		var rente = SimulateurPer.sortie(projection(32310, 390, 47634, 0, 9693), TypeSortie.RENTE, 0, 0.11, 64, 0.04,
				FISCALITE, 120);
		assertThat(rente.bilan().gainFiscalReel()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("Simulation complète : sortie mixte, rendement net annuel calculé, résultat cohérent")
	void simulationComplete() {
		var r = simuler(Saisie.de("10000", "6000", 30).mensuel("200").profil(ProfilGestion.DYNAMIQUE)
				.sortie(TypeSortie.MIXTE, "50").demande());

		assertThat(r.capital()).isGreaterThan(r.versementsCumules());
		assertThat(r.fraisEstimes()).isPositive();
		assertThat(r.sortie().capital()).isNotNull();
		assertThat(r.sortie().rente().renteNetteMensuelle()).isPositive();
		assertThat(r.sortie().bilan().rendementNetAnnuelPct()).isNotNull();
	}

	@Test
	@DisplayName("Hypothèses : PER en vigueur, frais pilotés 0,70 %, grille sécurisée, plafond minimum 4 710 €")
	void hypotheses() {
		var h = simulateur.hypotheses();

		assertThat(h.anneeEnCours()).isEqualTo(2026);
		assertThat(h.rendementFondsEurosPct()).isEqualByComparingTo("2.50");
		assertThat(h.fraisFondsEurosPct()).isEqualByComparingTo("0.65");
		assertThat(h.profils().get(1).fraisUcPct()).isEqualByComparingTo("0.70");
		assertThat(h.profils().get(1).partFondsEurosPct()).isEqualByComparingTo("50");
		assertThat(h.gestionLibre().fraisUcPct()).isEqualByComparingTo("0.50");
		assertThat(h.gestionLibre().rendementUcPct()).isEqualByComparingTo("4.00");
		assertThat(h.grille()).filteredOn(p -> p.profil() == ProfilGestion.EQUILIBRE)
				.extracting(SimulateurPer.Palier::partSecuriseePct).usingElementComparator(BigDecimal::compareTo)
				.containsExactly(new BigDecimal("80"), new BigDecimal("60"), new BigDecimal("50"), new BigDecimal("50"));
		assertThat(h.plafondMinimum()).isEqualByComparingTo("4710");
		assertThat(h.tmis()).containsExactly(0, 11, 30, 41, 45);
		assertThat(h.provisoires()).isTrue();
		assertThat(h.mentions()).containsExactly("Estimation non contractuelle.", "Épargne bloquée.");
		assertThat(h.tauxConversionPct()).containsKey(64);
	}

	@Test
	@DisplayName("Interrupteur désactivé → 409")
	void desactive() {
		when(fonctionnalites.etats()).thenReturn(Map.of());
		assertThatThrownBy(simulateur::hypotheses).isInstanceOfSatisfying(DemandeRefusee.class,
				e -> assertThat(e.getStatut()).isEqualTo(HttpStatus.CONFLICT));
	}

	private static CalculPer.Projection projection(double verseDeduit, double verseNonDeduit, double capitalDeduit,
			double capitalNonDeduit, double economies) {
		return new CalculPer.Projection(verseDeduit, verseNonDeduit, capitalDeduit, capitalNonDeduit, economies,
				List.of(), List.of(), List.of(), 0,
				List.<double[]>of(new double[] { 0, -(verseDeduit + verseNonDeduit) }));
	}

	@Test
	@DisplayName("CU-708 : nos frais → deux résultats identiques, 0 € d'écart")
	void memesFrais() {
		var c = simulateur.simuler(Saisie.de("5000", "6000", 30).mensuel("100").demande());

		assertThat(c.avecVosValeurs()).usingRecursiveComparison().withComparatorForType(BigDecimal::compareTo,
				BigDecimal.class).isEqualTo(c.avecNosFrais());
		assertThat(c.ecart()).isEqualByComparingTo("0");
		assertThat(c.avecNosFrais().montantInvesti()).isEqualByComparingTo(c.avecNosFrais().versementsCumules());
	}

	@Test
	@DisplayName("CU-708 : 3 % sur versement initial, mensuel et annuel ; déduction et plafond sur le montant versé")
	void fraisDUneAutreBanque() {
		var c = simulateur.simuler(avecFrais(Saisie.de("5000", "5500", 30).ages(62, 64).mensuel("100").demande(), "2",
				"3", "1000"));
		var r = c.avecVosValeurs();

		// Décembre 2026 : 5 000 + 100 + 1 000 ; 2027 : 12 × 100 + 1 000.
		assertThat(r.versementsCumules()).isEqualByComparingTo("8300");
		assertThat(r.montantInvesti()).isEqualByComparingTo("8051");
		assertThat(r.annees().getFirst().deduit()).as("plafond de 5 500 € sur 6 100 € versés").isEqualByComparingTo("5500");
		assertThat(r.economiesImpot()).isEqualByComparingTo(c.avecNosFrais().economiesImpot());
		assertThat(c.ecart()).isPositive()
				.isEqualByComparingTo(c.avecNosFrais().capital().subtract(r.capital()));
		assertThat(r.fraisEstimes()).as("frais sur versement compris").isGreaterThan(new BigDecimal("249"));
	}

	@Test
	@DisplayName("CU-708 : sortie en capital, en rente et mixte → les deux résultats ont leur montant net")
	void sortiesDesDeuxResultats() {
		for (TypeSortie type : TypeSortie.values()) {
			var c = simulateur.simuler(avecFrais(Saisie.de("20000", "6000", 30).sortie(type, "40").demande(), "2", "3", "0"));
			if (type != TypeSortie.RENTE) {
				assertThat(c.avecVosValeurs().sortie().capital().capitalNet()).isPositive()
						.isLessThan(c.avecNosFrais().sortie().capital().capitalNet());
			}
			if (type != TypeSortie.CAPITAL) {
				assertThat(c.avecVosValeurs().sortie().rente().renteNetteMensuelle()).isPositive()
						.isLessThan(c.avecNosFrais().sortie().rente().renteNetteMensuelle());
			}
		}
	}

	@Test
	@DisplayName("CU-708 : PER en perte, 10 000 € déduits, capital 9 500 €, TMI 11 % → impôt 1 045 € ; perte au prorata")
	void contratEnPerte() {
		var s = SimulateurPer.sortie(projection(10_000, 0, 9_500, 0, 0), TypeSortie.CAPITAL, 1, 0.11, 64, 0.04, FISCALITE,
				12);
		assertThat(s.capital().impotVersements()).isEqualByComparingTo("1045");
		assertThat(s.capital().impotGains()).isEqualByComparingTo("0");
		assertThat(s.capital().capitalNet()).isEqualByComparingTo("8455");

		var avecNonDeduits = SimulateurPer.sortie(projection(6_000, 4_000, 5_700, 3_800, 0), TypeSortie.CAPITAL, 1, 0.11,
				64, 0.04, FISCALITE, 12);
		assertThat(avecNonDeduits.capital().impotVersements()).as("6 000 − 300 = 5 700 € imposés")
				.isEqualByComparingTo("627");
	}

	@Test
	@DisplayName("CU-708 : 5 % acceptés, 5,01 % refusés, pour les frais de gestion et sur versement")
	void limitesDesFrais() {
		Demande d = Saisie.de("5000", "6000", 30).demande();
		assertThat(simuler(avecFrais(d, "5", "5", "0")).capital()).isPositive();
		var trop = avecFrais(d, "5.01", "5.01", "0");
		String message = "Les frais doivent être compris entre 0 et 5 %.";
		assertThatThrownBy(() -> simulateur.simuler(trop)).isInstanceOfSatisfying(SimulationRefusee.class,
				e -> assertThat(e.getChamps()).containsOnly(Map.entry("fraisFondsEurosPct", message),
						Map.entry("fraisUcPct", message), Map.entry("fraisVersementPct", message)));
	}

	@Test
	@DisplayName("CU-708 : estimation de la souscription = nos frais et nos hypothèses, à l'âge réel")
	void estimation() {
		var c = simulateur.simuler(Saisie.de("5000", "6000", 30).mensuel("100").profil(ProfilGestion.EQUILIBRE).demande());

		assertThat(simulateur.estimer(40, 64, new BigDecimal("5000"), new BigDecimal("100"), null,
				ProfilGestion.EQUILIBRE)).isEqualByComparingTo(c.avecNosFrais().capital());
		assertThatThrownBy(() -> simulateur.estimer(64, 64, BigDecimal.TEN, null, null, ProfilGestion.EQUILIBRE))
				.isInstanceOf(SimulationRefusee.class);
	}

}
