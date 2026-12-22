package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.versement.VersementsLibres.Demande;

// CU-567 contre un vrai PostgreSQL : support retiré du catalogue, ou devenu inadapté, entre le récapitulatif et la
// signature. Versement abandonné, message prévu (jamais une erreur technique), ni débit ni ordre, puis un nouveau
// versement accepté. Les tests avec des simulacres ne voient pas ce défaut : il vient de la transaction.
@SpringBootTest(properties = { "FONCTIONNALITE_VERSEMENT_LIBRE=true", "FONCTIONNALITE_REPARTITION_GESTION_LIBRE=true" })
@Testcontainers
class SupportIndisponibleIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-support";
	private static final String CODE = "123456";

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

	@MockitoBean
	private ProfilClientService profils;

	private UUID cliente;
	private Long compteId;
	private String suffixe;
	private String uc;

	/** Cliente « équilibré » avec 2 000 € sur son compte courant et une unité de compte de risque 2 au catalogue. */
	@BeforeEach
	void cliente() {
		String reference = UUID.randomUUID().toString();
		suffixe = reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Support" + suffixe, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				"SU" + suffixe, LocalDate.of(2034, 1, 1)));
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "200000, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero,
				identifiants.creer().getId());
		compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		uc = "QZ" + suffixe + "0001";
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, 'Crédit Euro ISR', 'Obligations', 'Crédit', 'PER|AV', 2, true,"
				+ " 0.1, 'actif', 100, date '2026-12-03', 'EUR', 'quotidienne', 'aucun', 'SG', now())", uc);
		ProfilKyc profil = mock(ProfilKyc.class);
		when(profil.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(cliente)).thenReturn(Optional.of(profil));
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
	}

	private long compter(String requete, Object... valeurs) {
		return sql.queryForObject(requete, Long.class, valeurs);
	}

	private UUID jusquAuCode(String contrat, RepartitionGestionLibre.Demande repartition) {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal("500"), repartition));
		service.envoyerCode(JETON, id);
		return id;
	}

	@ParameterizedTest(name = "{0}, {1}, support {2}")
	@CsvSource({ "PER, NOUVELLE, retiré", "PER, ACTUELLE, retiré", "AV, NOUVELLE, retiré", "AV, ACTUELLE, retiré",
			"PER, NOUVELLE, inadapté", "PER, ACTUELLE, inadapté", "AV, NOUVELLE, inadapté", "AV, ACTUELLE, inadapté" })
	void versementAbandonneAvecLeMessagePrevu(Produit produit, Choix choix, String cas) {
		String contrat = produit + "-S" + suffixe;
		gestion.initialiser(contrat, cliente, produit, produit == Produit.PER ? 2050 : null, "EQUILIBRE");
		sql.update("update gestion.contrat_gestion set mode = 'LIBRE' where numero_contrat = ?", contrat);
		var nouvelle = new RepartitionGestionLibre.Demande(Choix.NOUVELLE, Saisie.POURCENTAGE,
				List.of(new LigneChoisie(FondsEuros.CODE, new BigDecimal("60")),
						new LigneChoisie(uc, new BigDecimal("40"))));
		if (choix == Choix.ACTUELLE) {
			service.signer(JETON, jusquAuCode(contrat, nouvelle), CODE);
		}
		long solde = compter("select solde_centimes from compte where id = ?", compteId);
		long ordres = compter("select count(*) from ordres.ordre where numero_contrat = ?", contrat);
		UUID id = jusquAuCode(contrat,
				choix == Choix.NOUVELLE ? nouvelle : new RepartitionGestionLibre.Demande(choix, null, null));
		boolean retire = "retiré".equals(cas);
		sql.update("update catalogue.support set " + (retire ? "statut = 'retiré'" : "niveau_risque = 7")
				+ " where code_isin = ?", uc);

		assertThatThrownBy(() -> service.signer(JETON, id, CODE)).isInstanceOf(DemandeRefusee.class)
				.hasMessage(retire
						? "Un support de votre répartition n'est plus disponible. Choisissez une nouvelle répartition."
						: "Ce support ne correspond pas à votre profil")
				.extracting(refus -> ((DemandeRefusee) refus).getStatut()).isEqualTo(HttpStatus.GONE);

		assertThat(sql.queryForObject("select statut from versement.versement_libre where id = ?", String.class, id))
				.isEqualTo("ABANDONNE");
		assertThat(sql.queryForList("select resultat from versement.signature_versement where versement_id = ? "
				+ "order by id", String.class, id)).containsExactly("CODE_ENVOYE", "CORRECT", "ABANDONNE");
		assertThat(compter("select solde_centimes from compte where id = ?", compteId)).isEqualTo(solde);
		assertThat(compter("select count(*) from ordres.ordre where numero_contrat = ?", contrat)).isEqualTo(ordres);

		// La cliente refait un versement tout de suite, avec un support disponible.
		UUID suivant = jusquAuCode(contrat, new RepartitionGestionLibre.Demande(Choix.NOUVELLE, Saisie.POURCENTAGE,
				List.of(new LigneChoisie(FondsEuros.CODE, new BigDecimal("100")))));
		assertThat(service.signer(JETON, suivant, CODE).statut()).isEqualTo("SIGNE");
	}

}
