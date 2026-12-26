package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.RegistreControles;
import com.example.compteunique.conformite.ServiceSanctions;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.IdentifiantConnexion;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.decouverte.DocumentsProduits;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.Demande;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneActuelle;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Frequence;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie;
import com.example.compteunique.simulateurper.SimulateurPer;
import com.example.compteunique.souscription.GestionAvantSignature.DemandeGestion;
import com.example.compteunique.souscription.GestionRefusee.EtapeACorriger;
import com.example.compteunique.souscription.SouscriptionService.DemandeVersement;
import com.example.compteunique.souscription.SouscriptionService.Etape;
import com.example.compteunique.souscription.SouscriptionService.Etat;
import com.example.compteunique.souscription.SouscriptionService.VersionsVues;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;
import com.example.compteunique.versement.RemboursementVersements;

// SOU-02 (CU-528) contre un vrai PostgreSQL : migration V69 conforme aux entités ; contrat créé dans le mode choisi avant
// la signature, ordres du premier versement, dernière répartition validée ; refus à la signature avec leur message, sans
// contrat, débit ni ordre. Modules Gestion, Catalogue, Ordres et Conformité réels ; SMS, profil et sanctions simulés.
@SpringBootTest(properties = { "FONCTIONNALITE_REPARTITION_GESTION_LIBRE=true",
		"app.fonctionnalites.simulateur-av=true", "app.fonctionnalites.simulateur-per=true" })
@Testcontainers
class GestionAvantSignatureIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-it";
	private static final String CODE = "123456";
	private static final String FE = FondsEuros.CODE;
	private static final String UC = "QZ0000009001";
	private static final long SOLDE = 10_000_000L;

	@Autowired
	private SouscriptionService service;
	@Autowired
	private SouscriptionControlee controlee;
	@Autowired
	private SouscriptionController routes;
	@Autowired
	private ModeDeGestion gestion;
	@Autowired
	private RepartitionGestionLibre libre;
	@Autowired
	private RemboursementVersements remboursement;
	@Autowired
	private DossierService dossiers;
	@Autowired
	private IdentifiantConnexionService identifiants;
	@Autowired
	private CompteRepository comptesEnBase;
	@Autowired
	private JdbcTemplate sql;
	@Autowired
	private SimulateurAssuranceVie simulateurAv;
	@Autowired
	private TauxDuContrat taux;

	@MockitoBean
	private CompteService comptes;
	@MockitoBean
	private CodesSms codes;
	@MockitoBean
	private ProfilClientService profils;
	@MockitoSpyBean
	private DocumentsProduits documents;
	@Autowired
	private RegistreControles registre;
	@Autowired
	private ControleConformite conformite;
	@MockitoBean
	private ServiceSanctions sanctions;

	private Long compteId;
	private UUID cliente;

	/** Cliente au profil équilibré, 100 000 € sur le compte courant ; catalogue : un support par nature. */
	@BeforeEach
	void cliente() {
		sql.update("delete from catalogue.support");
		support(UC, "Crédit Euro ISR", 2, true);
		support("QZ0000009002", "Actions Monde", 4, true);
		support("QZ0000009003", "Private Equity", 4, false);
		support("QZ0000009004", "Actions Émergentes", 6, true);
		String reference = UUID.randomUUID().toString();
		String piece = "IT" + reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Gestion" + piece, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				piece, LocalDate.of(2034, 1, 1)));
		IdentifiantConnexion identifiant = identifiants.creer();
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "?, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero, identifiant.getId(), SOLDE);
		compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(comptes.compteDe(cliente)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(comptes.identifiantMasque(cliente)).thenReturn("•••••001");
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		doReturn(true).when(documents).peutContinuer(eq(cliente), any());
		when(sanctions.interroger(any())).thenReturn(ServiceSanctions.Resultat.AUCUNE_CORRESPONDANCE);
		profil("EQUILIBRE");
	}

	private void profil(String investisseur) {
		ProfilKyc kyc = mock(ProfilKyc.class);
		Reponses reponses = mock(Reponses.class);
		when(reponses.anneeDepartRetraite()).thenReturn(2050);
		when(kyc.getReponses()).thenReturn(reponses);
		when(kyc.getCustomerId()).thenReturn(cliente);
		when(kyc.getProfilInvestisseur()).thenReturn(investisseur);
		when(profils.profilValide(cliente)).thenReturn(Optional.of(kyc));
	}

	private void support(String code, String nom, int risque, boolean cote) {
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, ?, 'Fonds', 'Divers', 'PER|AV', ?, ?, 0.1, 'actif', 100,"
				+ " date '2026-12-03', 'EUR', 'quotidienne', 'aucun', 'SG', now())", code, nom, risque, cote);
	}

	private Etat verser(Produit produit, String montant) {
		return service.choisirVersement(JETON, produit,
				new DemandeVersement(new BigDecimal(montant), "REVENUS", null, null, null));
	}

	private Etat choisir(Produit produit, ModeGestion mode, ProfilGestion profil, Demande repartition) {
		return controlee.choisirGestion(JETON, produit, new DemandeGestion(mode, profil, repartition));
	}

	private static Demande nouvelle(Saisie saisie, String fondsEuros, String uc) {
		return new Demande(Choix.NOUVELLE, saisie, List.of(new LigneChoisie(FE, new BigDecimal(fondsEuros)),
				new LigneChoisie(UC, new BigDecimal(uc))));
	}

	private Etat signer(Produit produit) {
		Etat vu = controlee.envoyerCode(JETON, produit);
		return signer(produit, vu);
	}

	private Etat signer(Produit produit, Etat vu) {
		return service.signer(JETON, produit, vu.souscriptionId(), CODE, new VersionsVues(vu.versionConditions(), vu.gestion().version()));
	}

	private static void refuse(Callable<?> action, String message, EtapeACorriger etape) {
		assertThatThrownBy(action::call).isInstanceOf(GestionRefusee.class).hasMessage(message)
				.extracting(r -> ((GestionRefusee) r).getEtape()).isEqualTo(etape);
	}

	private long compter(String requete, Object... valeurs) {
		return sql.queryForObject(requete, Long.class, valeurs);
	}

	private List<String> ordres(String contrat) {
		return sql.queryForList("select support_arrivee || ' ' || montant from ordres.ordre where numero_contrat = ? "
				+ "order by 1", String.class, contrat);
	}

	private void rienDeCree() {
		assertThat(compter("select solde_centimes from compte where id = ?", compteId)).isEqualTo(SOLDE);
		assertThat(compter("select count(*) from mouvement where compte_id = ?", compteId)).isZero();
		assertThat(compter("select count(*) from gestion.contrat_gestion where customer_id = ?", cliente)).isZero();
		assertThat(compter("select count(*) from souscription.souscription where customer_id = ? and "
				+ "numero_contrat is not null", cliente)).isZero();
	}

	private void contratSansReequilibrage(String contrat, ModeGestion mode) {
		assertThat(sql.queryForObject("select mode from gestion.contrat_gestion where numero_contrat = ?", String.class,
				contrat)).isEqualTo(mode.name());
		assertThat(sql.queryForList("select mode from gestion.changement_gestion where numero_contrat = ?", String.class,
				contrat)).containsExactly(mode.name());
		assertThat(compter("select count(*) from gestion.reequilibrage where numero_contrat = ?", contrat)).isZero();
		assertThat(compter("select count(*) from ordres.ordre where numero_contrat = ? and type <> 'VERSEMENT'", contrat))
				.isZero();
	}

	/** CU-708 : simulation avec les frais d'une autre banque, puis souscription : estimation et contrat avec nos frais. */
	@ParameterizedTest
	@EnumSource(Produit.class)
	void fraisSimulesJamaisReprisDansLeContrat(Produit produit) {
		BigDecimal quatre = new BigDecimal("4");
		BigDecimal initial = new BigDecimal("10000");
		BigDecimal cent = new BigDecimal("100");
		if (produit == Produit.AV) {
			var c = simulateurAv.simuler(new SimulateurAssuranceVie.Demande(initial, cent, Frequence.MENSUELLE, 8,
					ProfilGestion.EQUILIBRE, null, new BigDecimal("2.90"), quatre, quatre, quatre, quatre, false));
			assertThat(c.avecVosValeurs().capital()).isLessThan(c.avecNosFrais().capital());
			var estimation = routes.estimation(JETON, "av",
					new EstimationSimulation.Demande(initial, cent, Frequence.MENSUELLE, 8, null, null, null));
			assertThat(estimation.capital()).isEqualByComparingTo("22800").isEqualByComparingTo(c.avecNosFrais().capital());
			assertThat(estimation.profil()).isEqualTo(ProfilGestion.EQUILIBRE);
		} else {
			assertThat(routes.estimation(JETON, "per",
					new EstimationSimulation.Demande(initial, null, null, null, cent, null, 64)).capital())
					.isGreaterThan(initial);
			assertThatThrownBy(() -> routes.estimation(JETON, "per",
					new EstimationSimulation.Demande(initial, null, null, null, cent, null, 30)))
					.as("âge de départ déjà atteint").isInstanceOf(SimulateurPer.SimulationRefusee.class);
		}
		verser(produit, "10000");
		choisir(produit, ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE, null);

		Etat signee = signer(produit);

		String contrat = signee.numeroContrat();
		assertThat(compter("select sum(montant) from ordres.ordre where numero_contrat = ?", contrat))
				.as("tout le versement est investi").isEqualTo(10_000);
		assertThat(signee.frais()).isNotEmpty().allSatisfy(f -> {
			assertThat(f.tauxPct()).isLessThan(BigDecimal.ONE);
			assertThat(taux.taux(contrat, f.type())).hasValueSatisfying(
					t -> assertThat(t).isEqualByComparingTo(f.tauxPct()));
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	void libreSoixanteQuaranteDeuxOrdres(Produit produit) {
		verser(produit, "500");
		Etat recap = choisir(produit, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40"));
		assertThat(recap.gestion().repartition()).extracting(l -> l.nom() + " " + l.partPct() + " " + l.montant())
				.containsExactly("Fonds en euros 60.00 300.00", "Crédit Euro ISR 40.00 200.00");
		assertThat(recap.frais()).extracting(f -> f.type()).doesNotContain(TypeFrais.GESTION_PILOTEE);

		String contrat = signer(produit).numeroContrat();

		assertThat(ordres(contrat)).containsExactly(FE + " 300.00", UC + " 200.00");
		contratSansReequilibrage(contrat, ModeGestion.LIBRE);
		assertThat(libre.etat(contrat).actuelle()).extracting(LigneActuelle::codeSupport).containsExactly(FE, UC);
		assertThat(compter("select count(*) from souscription.souscription where numero_contrat = ? and "
				+ "mode_gestion = 'LIBRE' and gestion_choisie_le is not null", contrat)).isEqualTo(1);

		// Versement rejeté à l'exécution : chaque ordre du premier versement est remboursé, une seule fois.
		UUID premier = ContratsSouscrits.idPremierVersement(contrat);
		for (int i = 0; i < 2; i++) {
			remboursement.rembourser(OrdresService.idOrdre(premier, 1), contrat, new BigDecimal("200.00"), "rejet");
		}
		assertThat(compter("select solde_centimes from compte where id = ?", compteId)).isEqualTo(SOLDE - 30_000L);
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	void libreSansRepartitionToutSurLeFondsEnEuros(Produit produit) {
		verser(produit, "500");
		choisir(produit, ModeGestion.LIBRE, null, null);

		String contrat = signer(produit).numeroContrat();

		assertThat(ordres(contrat)).containsExactly(FE + " 500.00");
		contratSansReequilibrage(contrat, ModeGestion.LIBRE);
		assertThat(libre.etat(contrat).actuelle()).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	void choixRefuses(Produit produit) {
		verser(produit, "100");
		refuse(() -> choisir(produit, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40")),
				"Le montant minimum par support est de 50 €", EtapeACorriger.SUPPORTS);
		refuse(() -> choisir(produit, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "30")),
				"La répartition doit totaliser 100 %", EtapeACorriger.SUPPORTS);
		refuse(() -> choisir(produit, ModeGestion.PILOTEE, ProfilGestion.DYNAMIQUE, null),
				"Votre profil de gestion ne peut pas dépasser votre profil investisseur", EtapeACorriger.GESTION);
		refuse(() -> choisir(produit, null, null, null), GestionAvantSignature.MODE_REQUIS, EtapeACorriger.GESTION);
		refuse(() -> choisir(produit, ModeGestion.LIBRE, null, new Demande(Choix.ACTUELLE, null, null)),
				"Vous n'avez pas encore de répartition : choisissez une nouvelle répartition.", EtapeACorriger.SUPPORTS);
		refuse(() -> choisir(produit, ModeGestion.LIBRE, null, new Demande(Choix.NOUVELLE, Saisie.POURCENTAGE,
				List.of(new LigneChoisie("QZ0000009004", new BigDecimal("100"))))),
				"Ce support ne correspond pas à votre profil", EtapeACorriger.SUPPORTS);
		assertThat(service.etat(JETON, produit).gestion().choisieLe()).isNull();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	void mandatAPartirDuMinimum(Produit produit) {
		String minimum = "La gestion sous mandat demande un versement d'au moins 50 000,00 €";
		verser(produit, "49999.99");
		refuse(() -> choisir(produit, ModeGestion.MANDAT, ProfilGestion.EQUILIBRE, null), minimum,
				EtapeACorriger.GESTION);
		verser(produit, "50000");
		Etat recap = choisir(produit, ModeGestion.MANDAT, ProfilGestion.EQUILIBRE, null);
		assertThat(recap.frais()).extracting(f -> f.type()).containsExactly(TypeFrais.MANDAT);
		assertThat(recap.gestion().repartition()).noneMatch(GestionAvantSignature.LigneRepartition::nonCote);

		// Montant baissé après le choix : accepté, mais ni code ni signature tant que le mandat n'est pas corrigé.
		controlee.envoyerCode(JETON, produit);
		Etat baisse = verser(produit, "10000");
		assertThat(baisse.codeEnvoyeLe()).isNull();
		assertThat(baisse.gestion().refus()).isEqualTo(minimum);
		refuse(() -> controlee.envoyerCode(JETON, produit), minimum, EtapeACorriger.GESTION);
		assertThatThrownBy(() -> signer(produit, baisse)).isInstanceOf(DemandeRefusee.class)
				.hasMessage(SouscriptionService.CODE_REQUIS);
		rienDeCree();

		verser(produit, "50000");
		Etat signee = signer(produit);
		String contrat = signee.numeroContrat();
		contratSansReequilibrage(contrat, ModeGestion.MANDAT);
		assertThat(compter("select sum(montant) from ordres.ordre where numero_contrat = ?", contrat)).isEqualTo(50_000);
		assertThat(signee.gestion().mode()).isEqualTo(ModeGestion.MANDAT);
	}

	/** Souscription commencée avant la livraison (aucun mode en base) : mêmes ordres que l'ancienne signature. */
	@ParameterizedTest
	@EnumSource(Produit.class)
	void sansChoixIdentiqueAAvant(Produit produit) {
		verser(produit, "1234.57");
		assertThat(compter("select count(*) from souscription.souscription where customer_id = ? and mode_gestion is null",
				cliente)).isEqualTo(1);

		String contrat = signer(produit).numeroContrat();

		// Ancienne signature : contrat initialisé en gestion pilotée, puis versement réparti (ModeDeGestion.verser).
		String temoin = produit.name() + "-T" + cliente.toString().substring(0, 6);
		sql.update("update gestion.contrat_gestion set customer_id = ? where numero_contrat = ?", UUID.randomUUID(),
				contrat);
		gestion.initialiser(temoin, cliente, produit, 2050, "EQUILIBRE");
		gestion.verser(JETON, temoin, UUID.randomUUID(), new BigDecimal("1234.57"));
		assertThat(ordres(contrat)).isNotEmpty().isEqualTo(ordres(temoin));
		contratSansReequilibrage(contrat, ModeGestion.PILOTEE);
		assertThat(sql.queryForObject("select profil from gestion.contrat_gestion where numero_contrat = ?", String.class,
				contrat)).isEqualTo("EQUILIBRE");
	}

	/** Répartition en % recalculée pour le nouveau montant ; en euros, elle est à ressaisir. */
	@Test
	void montantModifieApresUneRepartition() {
		verser(Produit.AV, "500");
		choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40"));
		assertThat(verser(Produit.AV, "1000").gestion().repartition()).extracting(l -> l.montant().toPlainString())
				.containsExactly("600.00", "400.00");

		choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.MONTANT, "700", "300"));
		Etat etat = verser(Produit.AV, "900");
		assertThat(etat.gestion().refus()).isEqualTo("La répartition doit totaliser 100 %");
		assertThat(etat.gestion().etapeACorriger()).isEqualTo(EtapeACorriger.SUPPORTS);
		assertThat(etat.gestion().repartitionChoisie().lignes()).hasSize(2);
	}

	/** Support retiré entre le récapitulatif et la signature : le message prévu arrive à l'écran, rien n'est créé. */
	@ParameterizedTest
	@EnumSource(Produit.class)
	void supportRetireAvantLaSignature(Produit produit) throws Exception {
		verser(produit, "500");
		choisir(produit, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40"));
		Etat vu = controlee.envoyerCode(JETON, produit);
		long ordresAvant = compter("select count(*) from ordres.ordre");
		sql.update("update catalogue.support set statut = 'retire' where code_isin = ?", UC);

		MockMvcBuilders.standaloneSetup(routes).build()
				.perform(post("/souscriptions/" + produit.name().toLowerCase() + "/signature")
						.cookie(new jakarta.servlet.http.Cookie(ConnexionController.COOKIE_SESSION, JETON))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"souscriptionId\":" + vu.souscriptionId() + ",\"code\":\"" + CODE + "\",\"versionConditions\":\"" + vu.versionConditions()
								+ "\",\"versionGestion\":\"" + vu.gestion().version() + "\"}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.message").value("Un support de votre répartition n'est plus disponible. Choisissez "
						+ "une nouvelle répartition."))
				.andExpect(jsonPath("$.etape").value("SUPPORTS"));

		rienDeCree();
		assertThat(compter("select count(*) from ordres.ordre")).isEqualTo(ordresAvant);
		// Le refus est bien enregistré (transaction non annulée) : un nouveau code est nécessaire.
		assertThat(compter("select count(*) from souscription.souscription where customer_id = ? and code_hache is null",
				cliente)).isEqualTo(1);
	}

	/** Profil baissé puis catalogue changé entre le récapitulatif et la signature. */
	@Test
	void profilOuCatalogueChangeAvantLaSignature() {
		verser(Produit.AV, "500");
		choisir(Produit.AV, ModeGestion.LIBRE, null, new Demande(Choix.NOUVELLE, Saisie.POURCENTAGE,
				List.of(new LigneChoisie("QZ0000009002", new BigDecimal("100")))));
		Etat libreVu = controlee.envoyerCode(JETON, Produit.AV);
		profil("PRUDENT");
		refuse(() -> signer(Produit.AV, libreVu), "Ce support ne correspond pas à votre profil", EtapeACorriger.SUPPORTS);
		rienDeCree();

		verser(Produit.PER, "500");
		profil("EQUILIBRE");
		choisir(Produit.PER, ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE, null);
		Etat pilotee = controlee.envoyerCode(JETON, Produit.PER);
		support("QZ0000009005", "Actions Europe", 4, true);
		assertThatThrownBy(() -> signer(Produit.PER, pilotee)).hasMessage(SouscriptionService.GESTION_CHANGEE);
		rienDeCree();
		assertThat(signer(Produit.PER).etape()).isEqualTo(Etape.SIGNEE);
	}

	/** CU-348 : cliente PPE sans accord pour les supports : UC refusées par le serveur, fonds en euros accepté. */
	@Test
	void ppeSansAccordPourLesSupports() {
		verser(Produit.AV, "500");
		choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40"));
		when(sanctions.interroger(any())).thenReturn(ServiceSanctions.Resultat.CORRESPONDANCE_PEP);

		refuse(() -> choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "50", "50")),
				ControleConformite.EN_COURS_DE_VALIDATION, EtapeACorriger.SUPPORTS);
		// La répartition déjà enregistrée ne passe plus non plus : ni code ni signature.
		refuse(() -> controlee.envoyerCode(JETON, Produit.AV), ControleConformite.EN_COURS_DE_VALIDATION,
				EtapeACorriger.SUPPORTS);

		assertThat(choisir(Produit.AV, ModeGestion.LIBRE, null, null).gestion().refus()).isNull();
		assertThat(controlee.envoyerCode(JETON, Produit.AV).statutControle()).isEqualTo("ATTENTE_RESPONSABLE");
		// Demande en attente : le choix est conservé, aucune modification.
		assertThatThrownBy(() -> choisir(Produit.AV, ModeGestion.PILOTEE, null, null))
				.hasMessage(ControleConformite.EN_COURS_DE_VALIDATION);
		assertThat(service.etat(JETON, Produit.AV).gestion().mode()).isEqualTo(ModeGestion.LIBRE);
	}

	@Test
	void doubleClicUnSeulContrat() throws Exception {
		verser(Produit.AV, "500");
		choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.MONTANT, "300", "200"));
		Etat vu = controlee.envoyerCode(JETON, Produit.AV);
		try (ExecutorService clics = Executors.newFixedThreadPool(2)) {
			List<Future<Etat>> signatures = clics
					.invokeAll(List.of(() -> signer(Produit.AV, vu), () -> signer(Produit.AV, vu)));
			// CU-705 : le second envoi reçoit la même confirmation.
			assertThat(signatures).allSatisfy(f -> assertThat(f.state()).isEqualTo(Future.State.SUCCESS));
			assertThat(signatures.get(0).get().numeroContrat()).isNotNull()
					.isEqualTo(signatures.get(1).get().numeroContrat());
		}
		assertThat(compter("select count(*) from gestion.contrat_gestion where customer_id = ?", cliente)).isEqualTo(1);
		assertThat(compter("select count(*) from mouvement where compte_id = ?", compteId)).isEqualTo(1);
		assertThat(compter("select count(*) from ordres.ordre o join gestion.contrat_gestion c on c.numero_contrat = "
				+ "o.numero_contrat where c.customer_id = ?", cliente)).isEqualTo(2);
	}

	/** CU-705 : les deux documents ouverts et cochés, avec le vrai module Découverte. */
	private void lireLesDocuments(Produit produit) {
		for (DocumentsProduits.Document document : DocumentsProduits.Document.values()) {
			documents.ouvrir(JETON, DocumentsProduits.Produit.valueOf(produit.name()), document);
			documents.cocher(JETON, DocumentsProduits.Produit.valueOf(produit.name()), document);
		}
	}

	private String gestionDe(String contrat) {
		return sql.queryForObject("select mode || ' ' || profil || ' ' || change_le from gestion.contrat_gestion "
				+ "where numero_contrat = ?", String.class, contrat);
	}

	/**
	 * CU-705 et CU-706 : deuxième contrat du même produit : documents à relire, contrôle de conformité refait, numéro
	 * différent, premier contrat inchangé, y compris quand la gestion du second change.
	 */
	@ParameterizedTest
	@EnumSource(Produit.class)
	void deuxiemeContrat(Produit produit) {
		doCallRealMethod().when(documents).peutContinuer(eq(cliente), any());
		assertThatThrownBy(() -> verser(produit, "500")).hasMessage(SouscriptionService.DOCUMENTS_REQUIS);
		lireLesDocuments(produit);
		verser(produit, "500");
		assertThat(service.etat(JETON, produit).documentsLus()).isTrue();
		Etat premier = signer(produit);
		assertThat(premier.etape()).isEqualTo(Etape.SIGNEE);
		assertThat(premier.documentsLus()).as("résumé de la confirmation").isTrue();

		// Page rechargée, comme si la réponse de la signature s'était perdue : le contrat est dans la liste, une fois.
		Etat recharge = service.etat(JETON, produit);
		assertThat(recharge.etape()).isEqualTo(Etape.VERSEMENT);
		assertThat(recharge.montant()).isNull();
		assertThat(recharge.documentsLus()).isFalse();
		assertThat(recharge.contrats()).extracting(c -> c.numeroContrat()).containsExactly(premier.numeroContrat());
		assertThatThrownBy(() -> verser(produit, "700")).hasMessage(SouscriptionService.DOCUMENTS_REQUIS);

		String gestionA = gestionDe(premier.numeroContrat());
		lireLesDocuments(produit);
		verser(produit, "700");
		Etat second = signer(produit);

		assertThat(second.numeroContrat()).isNotEqualTo(premier.numeroContrat());
		assertThat(second.montant()).isEqualByComparingTo("700");
		assertThat(second.documentsLus()).isTrue();
		assertThat(service.etat(JETON, produit).documentsLus()).as("souscription suivante").isFalse();
		assertThat(compter("select solde_centimes from compte where id = ?", compteId)).isEqualTo(SOLDE - 120_000L);
		assertThat(sql.queryForList("select distinct souscription_id from conformite.controle where customer_id = ? "
				+ "and operation = 'SOUSCRIPTION' and utilise_le is not null", Long.class, cliente))
				.containsExactlyInAnyOrder(premier.souscriptionId(), second.souscriptionId());
		assertThat(compter("select count(*) from decouverte.consultation_document where customer_id = ? "
				+ "and souscription_id = ? and servie_le is not null", cliente, premier.souscriptionId())).isEqualTo(2);

		gestion.choisir(JETON, second.numeroContrat(), ModeGestion.LIBRE, null);
		assertThat(gestionDe(second.numeroContrat())).startsWith("LIBRE");
		assertThat(gestionDe(premier.numeroContrat())).isEqualTo(gestionA).startsWith("PILOTEE");
	}

	/** CU-705 : deux onglets commencent une souscription au même moment : une seule est enregistrée. */
	@Test
	void deuxSouscriptionsCommenceesEnsemble() throws Exception {
		try (ExecutorService onglets = Executors.newFixedThreadPool(2)) {
			assertThat(onglets.invokeAll(List.of(() -> verser(Produit.PER, "500"), () -> verser(Produit.PER, "600"))))
					.allSatisfy(f -> assertThat(f.state()).isEqualTo(Future.State.SUCCESS));
		}
		assertThat(compter("select count(*) from souscription.souscription where customer_id = ?", cliente)).isEqualTo(1);
	}

	/** CU-705 : 2 codes faux, abandon, nouvelle souscription, 1 code faux : bloquée ; un nouvel abandon n'y change rien. */
	@Test
	void abandonSansContournerLeBlocage() {
		Long premiere = verser(Produit.AV, "500").souscriptionId();
		codeFaux();
		codeFaux();
		service.abandonner(JETON, Produit.AV, premiere);
		assertThat(sql.queryForObject("select statut from souscription.souscription where id = ?", String.class, premiere))
				.isEqualTo("ABANDONNEE");

		Long deuxieme = verser(Produit.AV, "300").souscriptionId();
		assertThat(deuxieme).isNotEqualTo(premiere);
		codeFaux();
		var fin = service.etat(JETON, Produit.AV).bloqueeJusquAu();
		assertThat(fin).isNotNull();

		service.abandonner(JETON, Produit.AV, deuxieme);
		assertThat(verser(Produit.AV, "200").bloqueeJusquAu()).isEqualTo(fin);
		assertThatThrownBy(() -> controlee.envoyerCode(JETON, Produit.AV)).isInstanceOf(DemandeRefusee.class)
				.extracting(r -> ((DemandeRefusee) r).getStatut().value()).isEqualTo(423);
		rienDeCree();
	}

	private void codeFaux() {
		Etat vu = controlee.envoyerCode(JETON, Produit.AV);
		assertThatThrownBy(() -> service.signer(JETON, Produit.AV, vu.souscriptionId(), "000000",
				new VersionsVues(vu.versionConditions(), vu.gestion().version()))).isInstanceOf(DemandeRefusee.class);
	}

	/**
	 * CU-705, réponse du PO à la question 3 : PPE sans contrat : l'accord obtenu avant de souscrire suffit ; avec un
	 * contrat, un nouvel accord est demandé, et la souscription ne peut pas être abandonnée en attendant.
	 */
	@Test
	void accordPpePourLesSupports() {
		when(sanctions.interroger(any())).thenReturn(ServiceSanctions.Resultat.CORRESPONDANCE_PEP);
		conformite.controlerProposition(cliente, Produit.AV);
		accorder("PROPOSITION");
		verser(Produit.AV, "500");
		assertThat(choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40")).gestion()
				.refus()).isNull();
		assertThat(compter("select count(*) from conformite.controle where customer_id = ? and operation = 'PROPOSITION'",
				cliente)).isEqualTo(1);
		controlee.envoyerCode(JETON, Produit.AV);
		accorder("SOUSCRIPTION");
		assertThat(signer(Produit.AV).etape()).isEqualTo(Etape.SIGNEE);

		Long seconde = verser(Produit.AV, "500").souscriptionId();
		refuse(() -> choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40")),
				ControleConformite.EN_COURS_DE_VALIDATION, EtapeACorriger.SUPPORTS);
		assertThatThrownBy(() -> service.abandonner(JETON, Produit.AV, seconde))
				.hasMessage(SouscriptionService.ABANDON_IMPOSSIBLE);
		accorder("PROPOSITION");
		assertThat(choisir(Produit.AV, ModeGestion.LIBRE, null, nouvelle(Saisie.POURCENTAGE, "60", "40")).gestion()
				.refus()).isNull();
		// L'arbitrage des contrats existants garde l'accord du produit.
		assertThat(conformite.controlerProposition(cliente, Produit.AV).poursuivre()).isTrue();
	}

	private void accorder(String operation) {
		registre.decider(sql.queryForObject("select max(id) from conformite.controle where customer_id = ? "
				+ "and operation = ?", Long.class, cliente, operation), true, "Responsable", "Test");
	}

}
