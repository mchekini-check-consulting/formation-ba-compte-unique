package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.IdentifiantConnexion;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.fiscalite.BaremesImpot;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.AnneeVersements;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.VersementSigne;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.Vue;

// PER-08 (CU-315) contre un vrai PostgreSQL : migration V51 conforme aux entités ; part déductible estimée au
// récapitulatif, enregistrée à la signature d'un versement libre PER (date d'encaissement, année, compartiment 1) dans
// la limite du plafond restant, tous PER de la cliente (décisions 1 et 1a) ; plafond changé avant la signature : refus,
// rien débité (F) ; assurance vie inchangée. CU-572 : année passée, consultée en janvier. SMS et profil simulés ; date
// réelle, sauf CU-572 (date métier ramenée ensuite à la date réelle).
@SpringBootTest(properties = { "FONCTIONNALITE_VERSEMENT_LIBRE=true", "FONCTIONNALITE_REPARTITION_GESTION_LIBRE=true",
		"FONCTIONNALITE_SITUATION_FISCALE=true", "app.test.date-metier-modifiable=true" })
@Testcontainers
class SituationFiscaleIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-fiscalite";
	private static final String CODE = "123456";

	@Autowired
	private VersementsLibres service;

	@Autowired
	private Fiscalite fiscalite;

	@Autowired
	private BaremesImpot baremes;

	@Autowired
	private DossierService dossiers;

	@Autowired
	private IdentifiantConnexionService identifiants;

	@Autowired
	private CompteRepository comptesEnBase;

	@Autowired
	private ModeDeGestion gestion;

	@Autowired
	private DateMetier dateMetier;

	@Autowired
	private JdbcTemplate sql;

	@MockitoBean
	private CompteService comptes;

	@MockitoBean
	private CodesSms codes;

	@MockitoBean
	private ProfilClientService profils;

	private Long compteId;
	private UUID cliente;
	private String suffixe;

	/** Cliente née en 1985, compte courant de 1 000 €, deux PER et une assurance vie en gestion libre. */
	@BeforeEach
	void cliente() {
		String reference = UUID.randomUUID().toString();
		suffixe = reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Fiscalite" + suffixe, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				"FI" + suffixe, LocalDate.of(2034, 1, 1)));
		IdentifiantConnexion identifiant = identifiants.creer();
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "100000, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero, identifiant.getId());
		compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		when(profils.profilValide(cliente)).thenReturn(Optional.of(mock(ProfilKyc.class)));
		// Un seul contrat par produit et par cliente (contrainte de la base).
		for (String contrat : new String[] { per(), "AV-FI" + suffixe }) {
			gestion.initialiser(contrat, cliente, contrat.startsWith("PER") ? Produit.PER : Produit.AV,
					contrat.startsWith("PER") ? 2050 : null, "EQUILIBRE");
			sql.update("update gestion.contrat_gestion set mode = 'LIBRE' where numero_contrat = ?", contrat);
		}
	}

	@AfterEach
	void dateReelle() {
		dateMetier.revenirALaDateReelle("Test CU-572");
	}

	private String per() {
		return "PER-F" + suffixe;
	}

	private long solde() {
		return sql.queryForObject("select solde_centimes from compte where id = ?", Long.class, compteId);
	}

	private Vue verser(String contrat, String montant) {
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, contrat, new BigDecimal(montant)));
		service.envoyerCode(JETON, id);
		return service.signer(JETON, id, CODE);
	}

	private Map<String, Object> enregistrement(UUID id) {
		return sql.queryForMap("select * from fiscalite.versement_per where origine = 'VERSEMENT_LIBRE' and reference = ?",
				id.toString());
	}

	@Test
	void partDeductibleEnregistreeALaSignatureDansLaLimiteDuPlafondRestant() {
		int annee = dateMetier.aujourdhui().getYear();
		fiscalite.saisir(JETON, new Saisie("500", annee, 30));

		Vue premier = verser(per(), "300");
		Vue second = verser(per(), "400");
		// Double validation : un seul enregistrement.
		service.signer(JETON, second.id(), CODE);

		assertThat(premier.estimationFiscale().partDeductible()).isEqualByComparingTo("300");
		assertThat(second.estimationFiscale().partDeductible()).isEqualByComparingTo("200");
		assertThat(second.estimationFiscale().partNonDeductible()).isEqualByComparingTo("200");
		assertThat(second.estimationFiscale().economieEstimee()).isEqualByComparingTo("60");
		Map<String, Object> ligne = enregistrement(second.id());
		assertThat(ligne).containsEntry("statut", "SIGNE").containsEntry("numero_contrat", per())
				.containsEntry("annee", annee);
		assertThat(((Number) ligne.get("compartiment")).intValue()).isEqualTo(1);
		assertThat((BigDecimal) ligne.get("part_deductible")).isEqualByComparingTo("200");
		assertThat((BigDecimal) ligne.get("part_non_deductible")).isEqualByComparingTo("200");
		assertThat(((java.sql.Date) ligne.get("date_encaissement")).toLocalDate()).isEqualTo(second.dateEncaissement());
		assertThat(sql.queryForObject("select count(*) from fiscalite.versement_per where customer_id = ?", Long.class,
				cliente)).isEqualTo(2);
		assertThat(fiscalite.situation(JETON).totalDeductible()).isEqualByComparingTo("500");
	}

	/** CU-545 (PER-26) scénario 2 de bout en bout : import confirmé, puis versement PER calculé avec le plafond importé. */
	@Test
	void situationImporteeDepuisLAvisUtiliseePourLeVersement() {
		int annee = dateMetier.aujourdhui().getYear();
		assertThat(baremes.tranches(2025)).hasSize(5);

		var vue = fiscalite.importer(JETON, new Fiscalite.Import("4710", annee, 30, "TEXTE"));

		assertThat(vue.enVigueur().origine()).isEqualTo("AVIS_IMPOSITION");
		assertThat(vue.plafondRestant()).isEqualByComparingTo("4710");
		assertThat(sql.queryForMap("select origine, methode_lecture from fiscalite.situation_fiscale where customer_id = ?",
				cliente)).containsEntry("origine", "AVIS_IMPOSITION").containsEntry("methode_lecture", "TEXTE");
		Vue versement = verser(per(), "300");
		assertThat(versement.estimationFiscale().partDeductible()).isEqualByComparingTo("300");
		assertThat(versement.estimationFiscale().economieEstimee()).isEqualByComparingTo("90");
	}

	@Test
	void plafondChangeAvantLaSignatureRefusSansDebit() {
		int annee = dateMetier.aujourdhui().getYear();
		fiscalite.saisir(JETON, new Saisie("100", annee, 30));
		UUID id = UUID.randomUUID();
		Vue recap = service.saisir(JETON, new Demande(id, per(), new BigDecimal("300")));
		assertThat(recap.estimationFiscale().partDeductible()).isEqualByComparingTo("100");
		service.envoyerCode(JETON, id);
		fiscalite.saisir(JETON, new Saisie("1000", annee, 30));

		assertThatThrownBy(() -> service.signer(JETON, id, CODE)).isInstanceOf(DemandeRefusee.class)
				.hasMessage(VersementsLibres.ESTIMATION_CHANGEE);

		assertThat(solde()).isEqualTo(100_000L);
		assertThat(enregistrement(id)).containsEntry("statut", "ESTIME");
		assertThat(service.consulter(JETON, id).estimationFiscale().partDeductible()).isEqualByComparingTo("300");
		service.envoyerCode(JETON, id);
		assertThat(service.signer(JETON, id, CODE).statut()).isEqualTo("SIGNE");
		assertThat(solde()).isEqualTo(70_000L);
	}

	@Test
	void assuranceVieSansEstimationFiscale() {
		fiscalite.saisir(JETON, new Saisie("5000", dateMetier.aujourdhui().getYear(), 30));

		Vue signe = verser("AV-FI" + suffixe, "100");

		assertThat(signe.estimationFiscale()).isNull();
		assertThat(sql.queryForObject("select count(*) from fiscalite.versement_per where customer_id = ?", Long.class,
				cliente)).isZero();
	}

	/** CU-572 : exemple du PO, versements signés en décembre 2026, page ouverte le 2 janvier 2027. */
	@Test
	void anneePasseeConsulteeEnJanvier() {
		dateMetier.changer(LocalDate.of(2026, 12, 28).atTime(10, 0), "Test CU-572");
		fiscalite.saisir(JETON, new Saisie("800", 2026, 30));
		Vue premier = verser(per(), "500");
		Vue autre = verser(per(), "300");
		Vue nonDeductible = verser(per(), "100");
		dateMetier.changer(LocalDate.of(2026, 12, 31).atTime(23, 50), "Test CU-572");
		fiscalite.saisir(JETON, new Saisie("900", 2026, 11));
		Vue dernier = verser(per(), "100");
		assertThat(dernier.dateEncaissement()).isEqualTo(LocalDate.of(2026, 12, 31));
		assertThat(fiscalite.situation(JETON).annees()).containsExactly(2026);
		// Une autre cliente, avec des versements en 2025 et en 2026.
		UUID autreCliente = UUID.randomUUID();
		for (LocalDate jour : new LocalDate[] { LocalDate.of(2025, 6, 2), LocalDate.of(2026, 6, 2) }) {
			assertThat(fiscalite.reprendre(new VersementSigne(autreCliente, Origine.SOUSCRIPTION, UUID.randomUUID().toString(),
					"PER-AUTRE", BigDecimal.valueOf(70), jour, jour.atTime(9, 0).atZone(DateMetier.PARIS).toOffsetDateTime()),
					LocalDate.of(1980, 1, 1))).isTrue();
		}

		dateMetier.changer(LocalDate.of(2027, 1, 2).atTime(10, 0), "Test CU-572");

		assertThat(fiscalite.situation(JETON).versements()).isEmpty();
		assertThat(fiscalite.situation(JETON).annees()).containsExactly(2027, 2026);
		AnneeVersements annee = verifier2026("900", "251"); // 240 € à 30 % + 11 € à 11 %
		assertThat(annee.versements()).hasSize(4).allSatisfy(v -> assertThat(v.numeroContrat()).isEqualTo(per()));
		assertThatThrownBy(() -> fiscalite.versements(JETON, 2025)).isInstanceOf(DemandeRefusee.class)
				.hasMessage("Vous n'avez pas de versement PER signé en 2025. Choisissez une autre année.");

		// Remboursements de janvier, partiel puis total : l'année du versement est corrigée.
		fiscalite.rembourser(cliente, Origine.VERSEMENT_LIBRE, premier.id().toString(), new BigDecimal("200"));
		verifier2026("700", "191");
		fiscalite.rembourser(cliente, Origine.VERSEMENT_LIBRE, autre.id().toString(), new BigDecimal("300"));
		fiscalite.rembourser(cliente, Origine.VERSEMENT_LIBRE, nonDeductible.id().toString(), new BigDecimal("100"));
		verifier2026("400", "101");
		// Nouvelle TMI et nouveau plafond en 2027 : rien ne change pour 2026.
		assertThat(fiscalite.saisir(JETON, new Saisie("9000", 2027, 41)).annee()).isEqualTo(2027);
		assertThat(verifier2026("400", "101").versements()).hasSize(4);
	}

	private AnneeVersements verifier2026(String total, String economie) {
		AnneeVersements annee = fiscalite.versements(JETON, 2026);
		assertThat(annee.totalDeductible()).isEqualByComparingTo(total);
		assertThat(annee.economieEstimee()).isEqualByComparingTo(economie);
		return annee;
	}

}
