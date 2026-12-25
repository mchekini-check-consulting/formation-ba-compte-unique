package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.GestionController.Choix;
import com.example.compteunique.gestion.GestionController.DemandeContrat;
import com.example.compteunique.gestion.GestionTestController.DemandeFrais;
import com.example.compteunique.gestion.GestionTestController.ModificationGrille;
import com.example.compteunique.gestion.GestionTestController.ModificationMandat;
import com.example.compteunique.gestion.GestionTestController.ModificationQuota;
import com.example.compteunique.gestion.ModeDeGestion.ChoixRefuse;
import com.example.compteunique.gestion.ModeDeGestion.ContratIntrouvable;
import com.example.compteunique.gestion.ModeDeGestion.DemandeInvalide;
import com.example.compteunique.gestion.ModeDeGestion.Etat;
import com.example.compteunique.gestion.ModeDeGestion.Mandat;
import com.example.compteunique.gestion.ModeDeGestion.ProfilRequis;
import com.example.compteunique.gestion.ModeDeGestion.Versement;
import com.example.compteunique.recette.JournalRecette;

// CU-314 / CU-338 : routes /gestion (cliente connectée) et /test/gestion (page de test).
class GestionControllersTest {

	private static final OffsetDateTime LE = OffsetDateTime.parse("2026-11-26T15:30:00+01:00");

	private final ModeDeGestion service = mock(ModeDeGestion.class);
	private final GestionController routes = new GestionController(service);
	private final ParametresGestion parametres = mock(ParametresGestion.class);
	private final FraisDuMandat frais = mock(FraisDuMandat.class);
	private final CompteService comptes = mock(CompteService.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final RepriseTauxContrats reprise = mock(RepriseTauxContrats.class);
	private final GestionTestController routesTest = new GestionTestController(parametres, frais, service, comptes,
			catalogue, journal, reprise);

	private static final Etat ETAT = new Etat(Produit.AV, "EQUILIBRE", true,
			new Mandat(new BigDecimal("1.50"), new BigDecimal("50000.00")), null);

	@Test
	@DisplayName("/test/gestion/frais : suppression des calculs d'un contrat de test")
	void suppressionDesFrais() {
		assertThat(routesTest.supprimerFrais("AV-TEST-0001").frais()).isEmpty();
		verify(frais).supprimerTest("AV-TEST-0001");
	}

	@Test
	@DisplayName("CU-529 : /test/gestion/reprise-taux rejoue la reprise et la journalise")
	void repriseDesTaux() {
		when(reprise.executer()).thenReturn(new RepriseTauxContrats.Resultat(List.of("AV-20288744"), 11));
		assertThat(routesTest.reprendreLesTaux().repris()).containsExactly("AV-20288744");
		verify(journal).enregistrer("/test/contrats", "Reprise des taux de frais", null,
				"contrats repris : 1, déjà renseignés : 11");
	}

	@Test
	@DisplayName("/gestion : état, création du contrat de test (201), choix (200) ; 400 si incomplet")
	void routesDeLaCliente() {
		when(service.etat("jeton", Produit.AV)).thenReturn(ETAT);
		when(service.creerContratDeTest("jeton", Produit.AV)).thenReturn(ETAT);
		when(service.choisir("jeton", "AV-1", ModeGestion.LIBRE, null)).thenReturn(ETAT);
		assertThat(routes.etat("jeton", Produit.AV)).isEqualTo(ETAT);
		when(service.etat("jeton", "AV-1")).thenReturn(ETAT);
		assertThat(routes.contrat("jeton", "AV-1")).isEqualTo(ETAT);
		assertThat(routes.creerContrat("jeton", new DemandeContrat(Produit.AV)).getStatusCode())
				.isEqualTo(HttpStatus.CREATED);
		assertThat(routes.choisir("jeton", new Choix("AV-1", ModeGestion.LIBRE, null)).getBody()).isEqualTo(ETAT);

		assertThat(routes.creerContrat("jeton", null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.choisir("jeton", new Choix("AV-1", null, null)).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.choisir("jeton", new Choix(null, ModeGestion.LIBRE, null)).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.choisir("jeton", null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	@DisplayName("/gestion : refus métier 422 avec message, profil à revalider 409, contrat absent 404, non connectée 401")
	void codesDeRefus() {
		assertThat(routes.refuse(new ChoixRefuse(ModeDeGestion.PROFIL_TROP_RISQUE)).getStatusCode().value())
				.isEqualTo(422);
		assertThat(routes.refuse(new AllocationImpossible("x")).getBody().message()).isEqualTo("x");
		assertThat(routes.conflit(new ProfilRequis()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(routes.introuvable(new ContratIntrouvable()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(routes.invalide(new DemandeInvalide("y")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routes.nonConnectee().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(routes.sansCompte().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("/test/gestion : paramètres, modifications et calcul des frais ; absente en preprod et prod")
	void routesDeTest() {
		GrilleHorizonPer ligne = new GrilleHorizonPer(ProfilGestion.DYNAMIQUE, 10, BigDecimal.TEN, BigDecimal.ONE, LE);
		QuotaNonCoteAv quota = new QuotaNonCoteAv(ProfilGestion.DYNAMIQUE, new BigDecimal("8"), LE);
		ParametreMandat mandat = new ParametreMandat(Produit.PER, new BigDecimal("50000"), LE);
		ContratGestion contrat = new ContratGestion("PER-TEST-1", UUID.randomUUID(), Produit.PER, 2041,
				ProfilGestion.EQUILIBRE, LE);
		FraisMandat calcule = new FraisMandat("PER-TEST-1", 2026, FraisMandat.Nature.TEST, LE, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE,
				BigDecimal.ONE, BigDecimal.ZERO);
		when(parametres.grille()).thenReturn(List.of(ligne));
		when(parametres.quotas()).thenReturn(List.of(quota));
		when(parametres.mandats()).thenReturn(List.of(mandat));
		when(parametres.contrats()).thenReturn(List.of(contrat));
		when(frais.derniers()).thenReturn(List.of(calcule));
		when(parametres.modifierGrille(anyLong(), any(), any(), any())).thenReturn(ligne);
		when(parametres.modifierQuota(any(), any(), any())).thenReturn(quota);
		ParametreGestionLibre minimum = new ParametreGestionLibre(new BigDecimal("50.00"), OffsetDateTime.now());
		when(parametres.gestionLibre()).thenReturn(minimum);
		when(parametres.modifierMinimumParSupport(any())).thenReturn(minimum);
		when(parametres.modifierMandat(any(), any(), any())).thenReturn(mandat);
		when(frais.calculer("PER-TEST-1")).thenReturn(calcule);

		var tout = routesTest.parametres();
		assertThat(tout.grille()).singleElement().satisfies(l -> {
			assertThat(l.aValider()).isTrue();
			assertThat(l.anneesMin()).isEqualTo(10);
		});
		assertThat(tout.quotas()).singleElement().extracting(GestionTestController.Quota::partMinNonCotePct)
				.isEqualTo(new BigDecimal("8"));
		assertThat(tout.mandats()).singleElement().extracting(GestionTestController.Mandat::produit)
				.isEqualTo(Produit.PER);
		assertThat(tout.contrats()).singleElement().extracting(GestionTestController.Contrat::mode)
				.isEqualTo(ModeGestion.PILOTEE);
		assertThat(tout.frais()).singleElement().extracting(GestionTestController.Frais::numeroContrat)
				.isEqualTo("PER-TEST-1");

		assertThat(routesTest.modifierGrille(1L, new ModificationGrille(BigDecimal.TEN, BigDecimal.ONE, null)).profil())
				.isEqualTo(ProfilGestion.DYNAMIQUE);
		assertThat(routesTest.modifierQuota(ProfilGestion.DYNAMIQUE, new ModificationQuota(BigDecimal.ONE, null)).profil())
				.isEqualTo(ProfilGestion.DYNAMIQUE);
		assertThat(tout.gestionLibre().minimumParSupport()).isEqualByComparingTo("50");
		assertThat(routesTest.modifierGestionLibre(new GestionTestController.ModificationGestionLibre(BigDecimal.TEN))
				.defautMinimumParSupport()).isEqualByComparingTo("50");
		assertThat(routesTest.modifierMandat(Produit.PER, new ModificationMandat(BigDecimal.ONE, BigDecimal.ONE))
				.produit()).isEqualTo(Produit.PER);
		assertThat(routesTest.calculer(new DemandeFrais("PER-TEST-1")).ecartEtablissement()).isZero();

		assertThat(routesTest.invalide(new DemandeInvalide("z")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(routesTest.introuvable(new ContratIntrouvable()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(routesTest.horsMandat(new FraisDuMandat.HorsMandat()).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);

		when(service.signalements()).thenReturn(List.of(new SignalementNonCote("AV-TEST-1", "FCPR",
				new BigDecimal("1500.00"), 6, ProfilGestion.PRUDENT, LE)));
		assertThat(routesTest.signalements()).singleElement().satisfies(s -> {
			assertThat(s.codeIsin()).isEqualTo("FCPR");
			assertThat(s.niveauRisque()).isEqualTo(6);
			assertThat(s.statut()).isEqualTo("A_TRAITER");
		});

		ConditionalOnProperty condition = GestionTestController.class.getAnnotation(ConditionalOnProperty.class);
		assertThat(condition.name()).containsExactly("app.test.ordres-simules");
		assertThat(condition.havingValue()).isEqualTo("true");
	}

	@Test
	@DisplayName("Lot 4 : GET /gestion/contrats renvoie les lignes des contrats de la cliente connectée")
	void lignesDesContrats() {
		var ligne = new ModeDeGestion.LigneContrat(Produit.AV, "AV-1", LE, ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE);
		when(service.contrats("jeton")).thenReturn(List.of(ligne));

		assertThat(routes.contrats("jeton")).containsExactly(ligne);
	}

	@Test
	@DisplayName("/test/gestion sans session : contrat de test par identifiant, versement réparti, frais du mandat, valeurs "
			+ "par défaut, signalements avec le nom du support")
	void routesDeRecette() {
		when(parametres.gestionLibre())
				.thenReturn(new ParametreGestionLibre(new BigDecimal("50.00"), OffsetDateTime.now()));
		UUID cliente = UUID.randomUUID();
		com.example.compteunique.compte.Compte compte = mock(com.example.compteunique.compte.Compte.class);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(comptes.compteParIdentifiant("29559120")).thenReturn(compte);
		ModeDeGestion.ContratVue vue = new ModeDeGestion.ContratVue("AV-TEST-1", LE, ModeGestion.PILOTEE,
				ProfilGestion.EQUILIBRE, LE, BigDecimal.ZERO, BigDecimal.ZERO, null, List.of(), null, List.of(), List.of());
		when(service.creerContratDeTest(cliente, Produit.AV))
				.thenReturn(new Etat(Produit.AV, "EQUILIBRE", true, null, vue));
		assertThat(routesTest.creerContrat(new GestionTestController.DemandeContrat("29559120", Produit.AV)).numeroContrat())
				.isEqualTo("AV-TEST-1");
		GestionTestController.DemandeContrat sansProduit = new GestionTestController.DemandeContrat("29559120", null);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> routesTest.creerContrat(sansProduit))
				.isInstanceOf(DemandeInvalide.class);

		UUID id = UUID.randomUUID();
		Versement versement = new Versement(id, BigDecimal.TEN, List.of());
		when(service.verserEnTest("AV-TEST-1", id, BigDecimal.TEN)).thenReturn(versement);
		assertThat(routesTest.verser(new GestionTestController.DemandeVersement("AV-TEST-1", id, BigDecimal.TEN)))
				.isEqualTo(versement);

		ContratGestion mandat = new ContratGestion("PER-TEST-1", cliente, Produit.PER, 2041, ProfilGestion.EQUILIBRE, LE);
		when(frais.contratsSousMandat()).thenReturn(List.of(mandat));
		when(frais.derniers()).thenReturn(List.of(new FraisMandat("PER-TEST-1", 2026, FraisMandat.Nature.ANNUEL, LE,
				BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO)));
		assertThat(routesTest.calculerAnnee().frais()).singleElement().satisfies(f -> {
			assertThat(f.annee()).isEqualTo(2026);
			assertThat(f.nature()).isEqualTo(FraisMandat.Nature.ANNUEL);
		});
		org.mockito.Mockito.verify(frais).calculerTest();
		routesTest.valeursParDefaut();
		org.mockito.Mockito.verify(parametres).revenirAuxValeursParDefaut();

		when(service.signalements()).thenReturn(List.of(new SignalementNonCote("AV-TEST-1", "QZ0000000868",
				new BigDecimal("1500"), 6, ProfilGestion.PRUDENT, LE)));
		assertThat(routesTest.signalements()).singleElement().satisfies(s -> assertThat(s.support()).isNull());
		assertThat(routesTest.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(routesTest.impossible(new ProfilRequis()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}

}
