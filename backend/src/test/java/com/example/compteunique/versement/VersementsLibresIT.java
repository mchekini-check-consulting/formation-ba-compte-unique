package com.example.compteunique.versement;

import java.util.List;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneActuelle;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.IdentifiantConnexion;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.versement.VersementsLibres.Demande;

// AV-03 (CU-332) / PER-05 (CU-350) contre un vrai PostgreSQL : migration V47 conforme aux entités ; débit du compte
// courant, mouvement, ordres et fiche dans une seule transaction (V8) : une panne au milieu n'en laisse aucun ; double
// validation : un seul débit ; remboursement d'un versement rejeté une seule fois (V9) ; code expiré : versement
// abandonné, gardé, jamais débité (PO 03/12/2026). SMS et profil simulés.
@SpringBootTest(properties = { "FONCTIONNALITE_VERSEMENT_LIBRE=true", "FONCTIONNALITE_REPARTITION_GESTION_LIBRE=true" })
@Testcontainers
class VersementsLibresIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-it";
	private static final String CODE = "123456";

	@Autowired
	private VersementsLibres service;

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
	private OrdresService ordresEnBase;

	@Autowired
	private EncaissementsVersementsLibres encaissements;

	@Autowired
	private RepartitionGestionLibre repartition;

	@MockitoSpyBean
	private ModeDeGestion gestion;

	@MockitoBean
	private CompteService comptes;

	@MockitoBean
	private CodesSms codes;

	@MockitoBean
	private ProfilClientService profils;

	private Long compteId;
	private String contrat;

	/** Cliente avec un compte courant de 1 000 € et une assurance vie en gestion libre (100 % fonds en euros). */
	@BeforeEach
	void cliente() {
		reset(gestion);
		String reference = UUID.randomUUID().toString();
		String piece = "IT" + reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Versement" + piece, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				piece, LocalDate.of(2034, 1, 1)));
		IdentifiantConnexion identifiant = identifiants.creer();
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		UUID cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "100000, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero, identifiant.getId());
		compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		when(profils.profilValide(cliente)).thenReturn(Optional.of(mock(ProfilKyc.class)));
		contrat = "AV-IT" + reference.substring(0, 6).toUpperCase();
		gestion.initialiser(contrat, cliente, Produit.AV, null, "EQUILIBRE");
		sql.update("update gestion.contrat_gestion set mode = 'LIBRE' where numero_contrat = ?", contrat);
	}

	private long solde() {
		return sql.queryForObject("select solde_centimes from compte where id = ?", Long.class, compteId);
	}

	private long compter(String requete, Object... valeurs) {
		return sql.queryForObject(requete, Long.class, valeurs);
	}

	private long ordres() {
		return compter("select count(*) from ordres.ordre where numero_contrat = ?", contrat);
	}

	private long mouvements(String type) {
		return compter("select count(*) from mouvement where compte_id = ? and type = ?", compteId, type);
	}

	@Test
	void versementSigneEnregistreEnBaseUneSeuleFois() {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("150")));
		assertThat(solde()).isEqualTo(100_000L);
		service.envoyerCode(JETON, id);

		service.signer(JETON, id, CODE);
		service.signer(JETON, id, CODE);

		assertThat(solde()).isEqualTo(85_000L);
		assertThat(mouvements("VERSEMENT_EPARGNE")).isEqualTo(1);
		assertThat(ordres()).isEqualTo(1);
		assertThat(sql.queryForObject("select statut from versement.versement_libre where id = ?", String.class, id))
				.isEqualTo("SIGNE");
		assertThat(compter("select count(*) from versement.ligne_versement where versement_id = ? and ordre_id = ?", id,
				OrdresService.idOrdre(id, 0))).isEqualTo(1);
		assertThat(sql.queryForList("select resultat from versement.signature_versement where versement_id = ? "
				+ "order by id", String.class, id)).containsExactly("CODE_ENVOYE", "CORRECT");
		// Suivi (PO 03/12/2026, « Versé le … ») : date d'encaissement de la fiche, retrouvée par l'ordre créé.
		assertThat(encaissements.parOrdre(contrat)).containsEntry(OrdresService.idOrdre(id, 0),
				sql.queryForObject("select date_encaissement from versement.versement_libre where id = ?",
						java.sql.Date.class, id).toLocalDate());
	}

	@Test
	void panneAuMilieuDeLaSignatureNiDebitNiVersement() {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("150")));
		service.envoyerCode(JETON, id);
		doThrow(new IllegalStateException("panne")).when(gestion).passerVersementLibre(anyString(), any(), any());

		assertThatThrownBy(() -> service.signer(JETON, id, CODE)).isInstanceOf(IllegalStateException.class);

		assertThat(solde()).isEqualTo(100_000L);
		assertThat(mouvements("VERSEMENT_EPARGNE")).isZero();
		assertThat(ordres()).isZero();
		assertThat(sql.queryForObject("select statut from versement.versement_libre where id = ?", String.class, id))
				.isEqualTo("A_SIGNER");
	}

	@Test
	void versementRejeteRembourseUneSeuleFois() {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("150")));
		service.envoyerCode(JETON, id);
		service.signer(JETON, id, CODE);
		UUID ordre = OrdresService.idOrdre(id, 0);

		remboursement.rembourser(ordre, contrat, new BigDecimal("150.00"), "Support suspendu");
		remboursement.rembourser(ordre, contrat, new BigDecimal("150.00"), "Support suspendu");

		assertThat(solde()).isEqualTo(100_000L);
		assertThat(mouvements("REMBOURS_EPARGNE")).isEqualTo(1);
		assertThat(sql.queryForObject("select statut from versement.remboursement where ordre_id = ?", String.class,
				ordre)).isEqualTo("REMBOURSE");
		assertThat(remboursement.rembourses(contrat)).containsExactly(ordre);
	}

	/** PO 03/12/2026 : code expiré sans signature valide → « abandonné », gardé, jamais débité, hors « En cours ». */
	@Test
	void codeExpireVersementAbandonneGardeSansDebit() {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("150")));
		service.envoyerCode(JETON, id);
		sql.update("update versement.versement_libre set code_envoye_le = code_envoye_le - interval '6 minutes' "
				+ "where id = ?", id);

		service.abandonnerLesCodesExpires();

		assertThat(sql.queryForObject("select statut from versement.versement_libre where id = ?", String.class, id))
				.isEqualTo("ABANDONNE");
		assertThat(compter("select count(*) from versement.versement_libre where id = ? and abandonne_le is not null "
				+ "and code_hache is null and montant = 150", id)).isEqualTo(1);
		assertThat(sql.queryForList("select resultat from versement.signature_versement where versement_id = ? "
				+ "order by id", String.class, id)).containsExactly("CODE_ENVOYE", "ABANDONNE");
		assertThat(solde()).isEqualTo(100_000L);
		assertThat(mouvements("VERSEMENT_EPARGNE")).isZero();
		assertThat(ordres()).isZero();
		assertThat(ordresEnBase.versementsEnCours(contrat)).isEmpty();
		assertThatThrownBy(() -> service.saisir(JETON, new Demande(id, contrat, new BigDecimal("150"))))
				.hasMessage(VersementsLibres.ABANDON);
	}

	/** PO 03/12/2026 : sans code demandé, abandonné 30 minutes après sa création ; pas avant. */
	@Test
	void sansCodeAbandonne30MinutesApresCreation() {
		UUID recent = UUID.randomUUID();
		service.saisir(JETON, new Demande(recent, contrat, new BigDecimal("150")));
		UUID ancien = UUID.randomUUID();
		service.saisir(JETON, new Demande(ancien, contrat, new BigDecimal("150")));
		sql.update("update versement.versement_libre set cree_le = cree_le - interval '31 minutes' where id = ?",
				ancien);

		service.abandonnerLesCodesExpires();

		assertThat(sql.queryForObject("select statut from versement.versement_libre where id = ?", String.class,
				ancien)).isEqualTo("ABANDONNE");
		assertThat(sql.queryForObject("select statut from versement.versement_libre where id = ?", String.class,
				recent)).isEqualTo("A_SIGNER");
		assertThat(solde()).isEqualTo(100_000L);
		assertThat(ordres()).isZero();
	}

	/** PO 03/12/2026 : blocage après 3 codes faux : vaut pour la cliente, sur tous ses contrats. */
	@Test
	void blocageSurTousLesContratsDeLaCliente() {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("150")));
		service.envoyerCode(JETON, id);
		sql.update("update versement.versement_libre set bloque_jusqu_au = now() + interval '30 minutes', "
				+ "numero_contrat = 'PER-AUTRE' where id = ?", id);
		UUID autre = UUID.randomUUID();
		service.saisir(JETON, new Demande(autre, contrat, new BigDecimal("150")));

		assertThatThrownBy(() -> service.envoyerCode(JETON, autre)).isInstanceOf(DemandeRefusee.class)
				.extracting(refus -> ((DemandeRefusee) refus).getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(solde()).isEqualTo(100_000L);
	}


	/**
	 * GL-01 (CU-525) contre un vrai PostgreSQL : migration V49 conforme aux entités ; « Nouvelle répartition » 60 % fonds
	 * en euros / 40 % sur une unité de compte cotée : deux ordres de 600 € et 400 €, parts gardées dans la fiche, la
	 * répartition devient la dernière validée ; puis « Selon ma répartition actuelle » sur 500 € : 300 € et 200 €.
	 */
	@Test
	void gestionLibreRepartitionChoisie() {
		String uc = "QZ" + contrat.substring(5, 11).replaceAll("[^A-Z0-9]", "0") + "0001";
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, 'Crédit Euro ISR', 'Obligations', 'Crédit', 'PER|AV', 2, true,"
				+ " 0.1, 'actif', 100, date '2026-12-03', 'EUR', 'quotidienne', 'aucun', 'SG', now())", uc);
		ProfilKyc kyc = mock(ProfilKyc.class);
		when(kyc.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(any())).thenReturn(Optional.of(kyc));
		sql.update("update compte set solde_centimes = 200000 where id = ?", compteId);
		UUID id = UUID.randomUUID();

		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("1000"), new RepartitionGestionLibre.Demande(
				Choix.NOUVELLE, Saisie.POURCENTAGE, List.of(new LigneChoisie(FondsEuros.CODE, new BigDecimal("60")),
						new LigneChoisie(uc, new BigDecimal("40"))))));
		service.envoyerCode(JETON, id);
		service.signer(JETON, id, CODE);

		assertThat(sql.queryForList("select montant from ordres.ordre where numero_contrat = ? order by montant desc",
				BigDecimal.class, contrat)).extracting(BigDecimal::toPlainString).containsExactly("600.00", "400.00");
		assertThat(sql.queryForObject("select choix_repartition from versement.versement_libre where id = ?",
				String.class, id)).isEqualTo("NOUVELLE");
		assertThat(sql.queryForList("select part_pct from versement.ligne_versement where versement_id = ? order by rang",
				BigDecimal.class, id)).extracting(BigDecimal::toPlainString).containsExactly("60.00", "40.00");
		assertThat(repartition.etat(contrat).actuelle()).extracting(LigneActuelle::codeSupport)
				.containsExactly(FondsEuros.CODE, uc);

		UUID suivant = UUID.randomUUID();
		var recap = service.saisir(JETON, new Demande(suivant, contrat, new BigDecimal("500"),
				new RepartitionGestionLibre.Demande(Choix.ACTUELLE, null, null)));
		assertThat(recap.repartition()).extracting(l -> l.montant().toPlainString()).containsExactly("300.00", "200.00");
		assertThat(compter("select count(*) from gestion.repartition_libre where numero_contrat = ?", contrat))
				.isEqualTo(2);
		assertThat(sql.queryForObject("select minimum_par_support from gestion.parametre_gestion_libre where id = 1",
				BigDecimal.class)).isEqualByComparingTo("50");
	}

}
