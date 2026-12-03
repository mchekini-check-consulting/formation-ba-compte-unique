package com.example.compteunique.versement;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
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

// AV-03 (CU-332) / PER-05 (CU-350) contre un vrai PostgreSQL : migration V46 conforme aux entités ; débit du compte
// courant, mouvement, ordres et fiche dans une seule transaction (V8) : une panne au milieu n'en laisse aucun ; double
// validation : un seul débit ; remboursement d'un versement rejeté une seule fois (V9). SMS et profil simulés.
@SpringBootTest(properties = "FONCTIONNALITE_VERSEMENT_LIBRE=true")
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

}
