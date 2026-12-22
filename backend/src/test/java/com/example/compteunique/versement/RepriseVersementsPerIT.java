package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.Vue;

// CU-564 contre un vrai PostgreSQL : versements PER signés sans ligne fiscale signée (interrupteur désactivé, ou avant
// PER-08) repris par ordre de date, une seule fois même si deux instances démarrent ensemble ; ligne « estimée »
// complétée ; ligne signée inchangée ; assurance vie et contrats de test ignorés.
@SpringBootTest(properties = { "FONCTIONNALITE_VERSEMENT_LIBRE=true", "FONCTIONNALITE_REPARTITION_GESTION_LIBRE=true",
		"FONCTIONNALITE_SITUATION_FISCALE=true",
		"app.fiscalite.reprise-demarrage-ms=86400000" })
@Testcontainers
class RepriseVersementsPerIT {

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
	private RepriseVersementsPer reprise;

	@MockitoSpyBean
	private Fonctionnalites fonctionnalites;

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

	private String per() {
		return "PER-F" + suffixe;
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

	private void interrupteur(boolean actif) {
		reset(fonctionnalites);
		if (!actif) {
			Map<String, Boolean> etats = new HashMap<>(fonctionnalites.etats());
			etats.put(Fiscalite.INTERRUPTEUR, false);
			doReturn(etats).when(fonctionnalites).etats();
		}
	}

	private long lignes() {
		return sql.queryForObject("select count(*) from fiscalite.versement_per where customer_id = ?", Long.class,
				cliente);
	}

	/** Souscription PER signée avant PER-08 : aucune ligne fiscale. */
	private String souscription(UUID titulaire, String montant, String signeeLe) {
		return sql.queryForObject("insert into souscription.souscription (customer_id, produit, statut, montant, "
				+ "origine_fonds, numero_contrat, cree_le, signee_le) values (?, 'PER', 'SIGNEE', ?, 'REVENUS', ?, "
				+ "?::timestamptz, ?::timestamptz) returning id::text", String.class, titulaire, new BigDecimal(montant),
				"PER-" + UUID.randomUUID().toString().substring(0, 8), signeeLe, signeeLe);
	}

	private Map<String, Object> ligneSouscription(String id) {
		return sql.queryForMap("select * from fiscalite.versement_per where origine = 'SOUSCRIPTION' and reference = ?", id);
	}

	private static void parts(Map<String, Object> ligne, String deductible, String nonDeductible) {
		assertThat(ligne).containsEntry("statut", "SIGNE");
		assertThat((BigDecimal) ligne.get("part_deductible")).isEqualByComparingTo(deductible);
		assertThat((BigDecimal) ligne.get("part_non_deductible")).isEqualByComparingTo(nonDeductible);
	}

	@Test
	void signesInterrupteurDesactiveReprisAlActivationUneSeuleFois() {
		int annee = dateMetier.aujourdhui().getYear();
		fiscalite.saisir(JETON, new Saisie("500", annee, 30));
		interrupteur(false);
		Vue premier = verser(per(), "300");
		Vue second = verser(per(), "400");
		verser("AV-FI" + suffixe, "100");
		assertThat(reprise.executer()).isZero();
		assertThat(lignes()).isZero();
		interrupteur(true);

		assertThat(reprise.executer()).isEqualTo(2);

		parts(enregistrement(premier.id()), "300", "0");
		parts(enregistrement(second.id()), "200", "200");
		assertThat(enregistrement(second.id())).containsEntry("numero_contrat", per());
		var avant = sql.queryForList("select * from fiscalite.versement_per where customer_id = ? order by id", cliente);
		assertThat(reprise.executer()).isZero();
		assertThat(sql.queryForList("select * from fiscalite.versement_per where customer_id = ? order by id", cliente))
				.isEqualTo(avant).hasSize(2);
		assertThat(fiscalite.situation(JETON).totalDeductible()).isEqualByComparingTo("500");
	}

	/** Versement de l'année précédente : calculé avec le plafond de son année, sans consommer celui de cette année. */
	@Test
	void versementDUneAnneePrecedente() {
		int annee = dateMetier.aujourdhui().getYear();
		int precedente = annee - 1;
		sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, annee_plafond, tmi, saisie_le) "
				+ "values (?, 1000, ?, 11, ?::timestamptz)", cliente, precedente, precedente + "-01-15 10:00:00+01");
		String ancienne = souscription(cliente, "1500", precedente + "-06-10 10:00:00+02");
		fiscalite.saisir(JETON, new Saisie("500", annee, 30));
		interrupteur(false);
		Vue recent = verser(per(), "400");
		interrupteur(true);

		assertThat(reprise.executer()).isEqualTo(2);

		parts(ligneSouscription(ancienne), "1000", "500");
		assertThat(ligneSouscription(ancienne)).containsEntry("annee", precedente);
		assertThat((BigDecimal) ligneSouscription(ancienne).get("economie_estimee")).isEqualByComparingTo("110");
		parts(enregistrement(recent.id()), "400", "0");
		assertThat(fiscalite.situation(JETON).totalDeductible()).isEqualByComparingTo("400");
		assertThat(fiscalite.situation(JETON).plafondRestant()).isEqualByComparingTo("100");
	}

	/** Interrupteur éteint entre le récapitulatif et la signature : la ligne « estimée » est complétée, pas doublée. */
	@Test
	void ligneEstimeeCompletee() {
		fiscalite.saisir(JETON, new Saisie("5000", dateMetier.aujourdhui().getYear(), 30));
		UUID id = UUID.randomUUID();
		service.saisir(JETON, new Demande(id, per(), new BigDecimal("150")));
		Object ligne = enregistrement(id).get("id");
		interrupteur(false);
		service.envoyerCode(JETON, id);
		service.signer(JETON, id, CODE);
		assertThat(enregistrement(id)).containsEntry("statut", "ESTIME");
		interrupteur(true);

		assertThat(reprise.executer()).isEqualTo(1);

		assertThat(lignes()).isEqualTo(1);
		parts(enregistrement(id), "150", "0");
		assertThat(enregistrement(id)).containsEntry("id", ligne);
	}

	/**
	 * Plafond 5 000 €, 4 000 € récents déjà comptés : 1 000 € déductibles sur les 2 000 € anciens. Deux instances
	 * démarrent en même temps ; une cliente en erreur (sans dossier) et un contrat de test ne changent rien.
	 */
	@Test
	void ancienVersementApresUnRecentAvecDeuxInstances() throws Exception {
		sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, annee_plafond, tmi, saisie_le) "
				+ "values (?, 5000, 2026, 30, timestamptz '2026-12-01 10:00:00+01')", cliente);
		sql.update("insert into fiscalite.versement_per (customer_id, origine, reference, numero_contrat, statut, montant, "
				+ "date_encaissement, annee, compartiment, part_deductible, part_non_deductible, tmi, economie_estimee, "
				+ "calcule_le) values (?, 'VERSEMENT_LIBRE', ?, 'PER-RECENT', 'SIGNE', 4000, date '2026-12-10', 2026, 1, "
				+ "4000, 0, 30, 1200, now())", cliente, UUID.randomUUID().toString());
		String enErreur = souscription(UUID.randomUUID(), "100", "2026-11-28 10:00:00+01");
		// 23 h 30 en temps universel : déjà le 29 à Paris.
		String ancienne = souscription(cliente, "2000", "2026-11-28 23:30:00+00");
		UUID test = UUID.randomUUID();
		Reponses reponses = mock(Reponses.class);
		when(reponses.anneeDepartRetraite()).thenReturn(2050);
		ProfilKyc profil = mock(ProfilKyc.class);
		when(profil.getReponses()).thenReturn(reponses);
		when(profil.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(test)).thenReturn(Optional.of(profil));
		gestion.creerContratDeTest(test, Produit.PER);

		try (var instances = Executors.newFixedThreadPool(2)) {
			List<Future<Integer>> passages = instances.invokeAll(List.<Callable<Integer>>of(reprise::executer,
					reprise::executer));
			assertThat(passages.get(0).get() + passages.get(1).get()).isEqualTo(1);
		}

		parts(ligneSouscription(ancienne), "1000", "1000");
		assertThat(((java.sql.Date) ligneSouscription(ancienne).get("date_encaissement")).toLocalDate())
				.isEqualTo(LocalDate.of(2026, 11, 29));
		assertThat(lignes()).isEqualTo(2);
		assertThat(sql.queryForObject("select count(*) from fiscalite.versement_per where customer_id = ? or "
				+ "(origine = 'SOUSCRIPTION' and reference = ?)", Long.class, test, enErreur)).isZero();
		sql.update("delete from souscription.souscription where id = ?", Long.valueOf(enErreur));
	}

}
