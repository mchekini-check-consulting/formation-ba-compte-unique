package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import com.example.compteunique.catalogue.Adequation;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.Allocation.Ligne;
import com.example.compteunique.gestion.Allocation.Montant;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TauxDuContrat;

// CU-544 (GP-01) : part de fonds en euros de la gestion pilotée, 75 / 50 / 25 % selon le profil (PER et AV).
class PartFondsEurosPiloteeTest {

	private static final ZonedDateTime LE = ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, DateMetier.PARIS);
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final BigDecimal MILLE = new BigDecimal("1000.00");

	/** Valeurs de la migration V54, et quota de non coté AV inchangé (V36). */
	private static final Map<ProfilGestion, BigDecimal> FONDS = Map.of(ProfilGestion.PRUDENT, new BigDecimal("75"),
			ProfilGestion.EQUILIBRE, new BigDecimal("50"), ProfilGestion.DYNAMIQUE, new BigDecimal("25"));
	private static final Map<ProfilGestion, BigDecimal> NON_COTE_AV = Map.of(ProfilGestion.PRUDENT, BigDecimal.ZERO,
			ProfilGestion.EQUILIBRE, new BigDecimal("4"), ProfilGestion.DYNAMIQUE, new BigDecimal("8"));

	private final CompteService comptes = mock(CompteService.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final SupportsEligibles supports = mock(SupportsEligibles.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final PositionsContrat positions = mock(PositionsContrat.class);
	private final OrdresService ordres = mock(OrdresService.class);
	private final ContratGestionRepository contrats = mock(ContratGestionRepository.class);
	private final ParametreMandatRepository mandats = mock(ParametreMandatRepository.class);
	private final GrilleHorizonPerRepository grille = mock(GrilleHorizonPerRepository.class);
	private final QuotaNonCoteAvRepository quotas = mock(QuotaNonCoteAvRepository.class);
	private final ReequilibrageRepository reequilibrages = mock(ReequilibrageRepository.class);
	private final ModeDeGestion service = new ModeDeGestion(comptes, profils, dateMetier, supports, catalogue, positions,
			ordres, contrats, mock(ChangementGestionRepository.class), mandats, grille, quotas, reequilibrages,
			mock(SignalementNonCoteRepository.class), mock(Adequation.class), mock(ParametresTarifaires.class),
			mock(TauxDuContrat.class), mock(com.example.compteunique.decouverte.DocumentsProduits.class), true);

	private final List<GrilleHorizonPer> lignesGrille = new ArrayList<>();

	PartFondsEurosPiloteeTest() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant("jeton")).thenReturn(compte);
		when(dateMetier.maintenant()).thenReturn(LE);
		when(dateMetier.aujourdhui()).thenReturn(LE.toLocalDate());
		ProfilKyc kyc = mock(ProfilKyc.class);
		when(kyc.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		Reponses reponses = mock(Reponses.class);
		when(reponses.anneeDepartRetraite()).thenReturn(2036);
		when(kyc.getReponses()).thenReturn(reponses);
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.of(kyc));
		for (ProfilGestion profil : ProfilGestion.values()) {
			QuotaNonCoteAv quota = new QuotaNonCoteAv(profil, NON_COTE_AV.get(profil), LE.toOffsetDateTime());
			quota.fondsEuros(FONDS.get(profil));
			when(quotas.findById(profil)).thenReturn(Optional.of(quota));
		}
		ajouterLigne(ProfilGestion.EQUILIBRE, 0, "80", "0");
		ajouterLigne(ProfilGestion.EQUILIBRE, 2, "60", "2");
		ajouterLigne(ProfilGestion.EQUILIBRE, 5, "40", "4");
		ajouterLigne(ProfilGestion.EQUILIBRE, 10, "20", "5");
		when(grille.findByProfilOrderByAnneesMinDesc(any())).thenAnswer(appel -> lignesGrille.stream()
				.filter(l -> l.getProfil() == appel.getArgument(0))
				.sorted((a, b) -> Integer.compare(b.getAnneesMin(), a.getAnneesMin())).toList());
		when(mandats.findById(any())).thenReturn(Optional.of(
				new ParametreMandat(Produit.AV, BigDecimal.TEN, LE.toOffsetDateTime())));
		when(supports.lister(any(), anyString())).thenReturn(AllocationTest.CATALOGUE);
	}

	private void ajouterLigne(ProfilGestion profil, int annees, String faibleRisque, String nonCote) {
		GrilleHorizonPer ligne = new GrilleHorizonPer(profil, annees, new BigDecimal(faibleRisque),
				new BigDecimal(nonCote), LE.toOffsetDateTime());
		ligne.fondsEuros(FONDS.get(profil));
		lignesGrille.add(ligne);
	}

	private ContratGestion contrat(String numero, Produit produit, Integer anneeRetraite, ProfilGestion profil) {
		ContratGestion contrat = new ContratGestion(numero, CLIENTE, produit, anneeRetraite, profil,
				LE.toOffsetDateTime());
		contrat.changer(ModeGestion.PILOTEE, profil, anneeRetraite, LE.toOffsetDateTime());
		when(contrats.findByNumeroContrat(numero)).thenReturn(Optional.of(contrat));
		when(contrats.findWithLockByNumeroContrat(numero)).thenReturn(Optional.of(contrat));
		return contrat;
	}

	private static BigDecimal somme(List<LigneVersementLibre> lignes, Predicate<LigneVersementLibre> filtre) {
		return lignes.stream().filter(filtre).map(LigneVersementLibre::montant).reduce(BigDecimal.ZERO,
				BigDecimal::add);
	}

	@ParameterizedTest(name = "{0} : {1} € de fonds en euros, au moins {2} € de non coté")
	@CsvSource({ "PRUDENT, 750, 0", "EQUILIBRE, 500, 40", "DYNAMIQUE, 250, 80" })
	@DisplayName("Scénario 1 : versement de 1 000 € en assurance vie pilotée")
	void versementAssuranceVie(ProfilGestion profil, String fondsEuros, String nonCoteMin) {
		contrat("AV-1", Produit.AV, null, profil);

		List<LigneVersementLibre> lignes = service.repartirVersementLibre("AV-1", MILLE);

		assertThat(somme(lignes, l -> FondsEuros.est(l.codeIsin()))).isEqualByComparingTo(fondsEuros);
		assertThat(somme(lignes, LigneVersementLibre::nonCote)).isGreaterThanOrEqualTo(new BigDecimal(nonCoteMin));
		assertThat(somme(lignes, l -> true)).isEqualByComparingTo(MILLE);
	}

	@ParameterizedTest(name = "à {1} ans de la retraite : part minimale à faible risque de {2} %")
	@CsvSource({ "2028, 2, 600", "2036, 10, 200" })
	@DisplayName("Scénario 2 : versement de 1 000 € au PER piloté Équilibré, 500 € sur le fonds en euros, part minimale "
			+ "à faible risque respectée, fonds en euros compris")
	void versementPer(int anneeRetraite, int annees, String faibleRisqueMin) {
		contrat("PER-1", Produit.PER, anneeRetraite, ProfilGestion.EQUILIBRE);
		Map<String, Integer> niveaux = new TreeMap<>();
		AllocationTest.CATALOGUE.forEach(s -> niveaux.put(s.codeIsin(), s.niveauRisque()));

		List<LigneVersementLibre> lignes = service.repartirVersementLibre("PER-1", MILLE);

		assertThat(annees).isPositive();
		assertThat(somme(lignes, l -> FondsEuros.est(l.codeIsin()))).isEqualByComparingTo("500");
		assertThat(somme(lignes, l -> FondsEuros.est(l.codeIsin())
				|| !l.nonCote() && niveaux.get(l.codeIsin()) <= Allocation.NIVEAU_FAIBLE_RISQUE_MAX))
				.isGreaterThanOrEqualTo(new BigDecimal(faibleRisqueMin));
		assertThat(somme(lignes, l -> true)).isEqualByComparingTo(MILLE);
	}

	@Test
	@DisplayName("Recette PO du 10/12/2026 : versement de 1 000 € au PER piloté Équilibré à 20 ans de la retraite : 500 € "
			+ "sur le fonds en euros, au moins 50 € de non coté (grille : 5 %), total exact de 1 000 €")
	void versementPerNonCote() {
		contrat("PER-1", Produit.PER, 2046, ProfilGestion.EQUILIBRE);

		List<LigneVersementLibre> lignes = service.repartirVersementLibre("PER-1", MILLE);

		assertThat(somme(lignes, l -> FondsEuros.est(l.codeIsin()))).isEqualByComparingTo("500");
		assertThat(somme(lignes, LigneVersementLibre::nonCote)).isGreaterThanOrEqualTo(new BigDecimal("50"));
		assertThat(lignes).filteredOn(LigneVersementLibre::nonCote).extracting(LigneVersementLibre::codeIsin)
				.containsExactly("NONCOTE");
		assertThat(somme(lignes, l -> true)).isEqualByComparingTo(MILLE);
	}

	@ParameterizedTest(name = "{0}, {1} ans et plus")
	@CsvSource({ "PRUDENT, 0, 90, 0", "PRUDENT, 2, 70, 1", "PRUDENT, 5, 50, 2", "PRUDENT, 10, 30, 3",
			"EQUILIBRE, 0, 80, 0", "EQUILIBRE, 2, 60, 2", "EQUILIBRE, 5, 40, 4", "EQUILIBRE, 10, 20, 5",
			"DYNAMIQUE, 0, 70, 0", "DYNAMIQUE, 2, 50, 3", "DYNAMIQUE, 5, 25, 6", "DYNAMIQUE, 10, 10, 8" })
	@DisplayName("Scénario 6 : aucune ligne de la grille PER ne dépasse 100 % ni ne refuse une allocation")
	void grillePerComplete(ProfilGestion profil, int annees, String faibleRisque, String nonCote) {
		Allocation allocation = Allocation.calculer(AllocationTest.CATALOGUE, new BigDecimal(nonCote),
				new BigDecimal(faibleRisque), FONDS.get(profil));

		assertThat(annees).isNotNegative();
		assertThat(allocation.lignes().stream().map(Ligne::partPct).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("100");
		List<Montant> montants = allocation.repartir(MILLE);
		assertThat(montants.stream().map(Montant::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo(MILLE);
		assertThat(montants).filteredOn(m -> FondsEuros.est(m.codeIsin())).singleElement()
				.satisfies(m -> assertThat(m.montant()).isEqualByComparingTo(FONDS.get(profil).multiply(BigDecimal.TEN)));
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource({ "PRUDENT", "EQUILIBRE", "DYNAMIQUE" })
	@DisplayName("Scénario 6 : quotas de l'assurance vie, fonds en euros et non coté ensemble sous 100 %")
	void quotasAssuranceVie(ProfilGestion profil) {
		Allocation allocation = Allocation.calculer(AllocationTest.CATALOGUE, NON_COTE_AV.get(profil), BigDecimal.ZERO,
				FONDS.get(profil));

		assertThat(allocation.lignes().stream().map(Ligne::partPct).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("100");
	}

	@Test
	@DisplayName("Scénario 4 : assurance vie pilotée Équilibré vers Prudent, ordres d'arbitrage « demandé » visant 75 % "
			+ "de fonds en euros sur la part cotée ; non coté détenu laissé en place, aucune position modifiée")
	void changementDeProfilAssuranceVie() {
		contrat("AV-1", Produit.AV, null, ProfilGestion.EQUILIBRE);
		Map<String, BigDecimal> encours = Map.of(FondsEuros.CODE, new BigDecimal("500.00"), "MONDE",
				new BigDecimal("500.00"), "NONCOTE", new BigDecimal("200.00"));
		when(positions.encoursParSupport("AV-1")).thenReturn(new TreeMap<>(encours));
		encours.forEach((isin, montant) -> when(ordres.montantDisponible("AV-1", isin)).thenReturn(montant));
		when(catalogue.support("MONDE")).thenReturn(Optional.of(support("MONDE", true)));
		when(catalogue.support("NONCOTE")).thenReturn(Optional.of(support("NONCOTE", false)));

		service.choisir("jeton", "AV-1", ModeGestion.PILOTEE, ProfilGestion.PRUDENT);

		List<DemandeOrdre> demandes = demandes();
		assertThat(demandes).allSatisfy(d -> assertThat(d.type()).isEqualTo(TypeOrdre.ARBITRAGE));
		// Part cotée de 1 000 € : 750 € de fonds en euros visés, soit 250 € achetés ; le reste sur ACTIONS et MONDE.
		assertThat(demandes.stream().filter(d -> FondsEuros.est(d.supportArrivee())).map(DemandeOrdre::montant)
				.reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("250");
		assertThat(demandes).noneSatisfy(d -> assertThat(List.of(d.supportDepart(), d.supportArrivee()))
				.contains("NONCOTE"));
		verify(reequilibrages).save(any());
		verify(positions, never()).enregistrerPositionTest(any(), any(), any(), any());
	}

	@Test
	@DisplayName("Scénario 4 (PER) : changement de profil en pilotée, tout le contrat rééquilibré selon la grille")
	void changementDeProfilPer() {
		contrat("PER-1", Produit.PER, 2036, ProfilGestion.DYNAMIQUE);
		when(positions.encoursParSupport("PER-1"))
				.thenReturn(new TreeMap<>(Map.of("MONDE", new BigDecimal("1000.00"))));
		when(ordres.montantDisponible("PER-1", "MONDE")).thenReturn(new BigDecimal("1000.00"));

		service.choisir("jeton", "PER-1", ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE);

		assertThat(demandes().stream().filter(d -> FondsEuros.est(d.supportArrivee())).map(DemandeOrdre::montant)
				.reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("500");
	}

	@Test
	@DisplayName("Rien ne change (même mode, même profil) : aucun ordre d'arbitrage")
	void sansChangementSansArbitrage() {
		contrat("AV-1", Produit.AV, null, ProfilGestion.EQUILIBRE);

		service.choisir("jeton", "AV-1", ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE);

		verify(ordres, never()).passer(any());
		verify(reequilibrages, never()).save(any());
	}

	private List<DemandeOrdre> demandes() {
		ArgumentCaptor<DemandeOrdre> captees = ArgumentCaptor.forClass(DemandeOrdre.class);
		verify(ordres, atLeastOnce()).passer(captees.capture());
		return captees.getAllValues();
	}

	private static SupportUc support(String isin, boolean cote) {
		return new SupportUc(isin, isin, "OPCVM", "Actions", "AV", 6, cote, BigDecimal.ONE, false, BigDecimal.TEN,
				LE.toLocalDate(), "EUR", "quotidienne", "aucun", "Gestion");
	}

}
