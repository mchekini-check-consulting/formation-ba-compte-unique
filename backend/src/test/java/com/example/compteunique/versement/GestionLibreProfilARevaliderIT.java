package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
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
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.LigneVue;
import com.example.compteunique.versement.VersementsLibres.Preparation;

// GL-01 (CU-525), recette PO du 04/12/2026, critère 10 : profil investisseur échu (« à revalider »), de bout en bout
// côté serveur, avec le vrai service du profil et un vrai PostgreSQL. La première lecture du profil échu enregistre
// le statut « à revalider » (CU-415) : l'étape « montant » se charge quand même (plus d'erreur 500 « read-only »),
// répartition limitée au fonds en euros, et le versement saisi va à 100 % sur le fonds en euros.
@SpringBootTest(properties = { "FONCTIONNALITE_VERSEMENT_LIBRE=true", "FONCTIONNALITE_REPARTITION_GESTION_LIBRE=true" })
@Testcontainers
class GestionLibreProfilARevaliderIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-profil-echu";

	@Autowired
	private VersementsLibres service;

	@Autowired
	private DossierService dossiers;

	@Autowired
	private IdentifiantConnexionService identifiants;

	@Autowired
	private CompteRepository comptesEnBase;

	@Autowired
	private ModeDeGestion gestion;

	@Autowired
	private JdbcTemplate sql;

	@MockitoBean
	private CompteService comptes;

	@MockitoBean
	private CodesSms codes;

	@Test
	void profilARevaliderPageChargeeFondsEurosSeul() {
		String reference = UUID.randomUUID().toString();
		String piece = "PR" + reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Revalider" + piece, null, "Léa",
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
		Long compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher("123456"));
		// Profil validé il y a 13 mois : revalidation due depuis un mois, statut « à revalider » pas encore enregistré.
		sql.update("insert into profil_client.profil_kyc (customer_id, version, version_questionnaire, valide_le, "
				+ "revalider_le, statut_matrimonial, situation_professionnelle, patrimoine, produits_detenus, objectif, "
				+ "horizon, reaction_baisse, perte_acceptable, finance_durable, plafond_retraite_euros, "
				+ "plafond_retraite_annee, tmi, annee_depart_retraite, profil_investisseur, score_investisseur, "
				+ "version_regles, profil_calcule_le) values (?, 1, 'V1', now() - interval '13 months', "
				+ "now() - interval '1 month', 'PACSE', 'SALARIE', 'PLUS_100K', 'AV_EUROS', 'RETRAITE', 'PLUS_8_ANS', "
				+ "'ATTENDRE', 'DE_10_A_30', 'AUCUNE', 52000, 2026, 41, 2050, 'PRUDENT', 1, 'V1', "
				+ "now() - interval '13 months')", cliente);
		String contrat = "AV-PR" + reference.substring(0, 6).toUpperCase();
		gestion.initialiser(contrat, cliente, Produit.AV, null, "PRUDENT");
		sql.update("update gestion.contrat_gestion set mode = 'LIBRE' where numero_contrat = ?", contrat);

		Preparation preparation = service.preparer(JETON, contrat);

		assertThat(preparation.repartitionLibre().active()).isTrue();
		assertThat(preparation.repartitionLibre().profilValide()).isFalse();
		assertThat(sql.queryForObject("select statut from profil_client.statut_publie where customer_id = ?",
				String.class, cliente)).isEqualTo("A_REVALIDER");
		// Deuxième ouverture de la page : statut déjà enregistré, rien de plus.
		assertThat(service.preparer(JETON, contrat).repartitionLibre().profilValide()).isFalse();

		UUID id = UUID.randomUUID();
		var recap = service.saisir(JETON, new Demande(id, contrat, new BigDecimal("500")));
		assertThat(recap.repartition()).extracting(LigneVue::codeSupport).containsExactly(FondsEuros.CODE);
		assertThat(recap.repartition()).extracting(l -> l.montant().toPlainString()).containsExactly("500.00");
		assertThat(recap.choixRepartition()).isEqualTo("FONDS_EUROS");
	}

}
