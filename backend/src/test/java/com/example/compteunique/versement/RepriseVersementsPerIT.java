package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.Vue;

// CU-564 contre un vrai PostgreSQL : versements PER signés sans ligne fiscale signée (interrupteur désactivé, ou avant
// PER-08) repris par ordre de date, une seule fois même si deux instances démarrent ensemble ; ligne « estimée »
// complétée ; ligne signée inchangée ; assurance vie et contrats de test ignorés. CU-569 : versements remboursés.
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

	@MockitoSpyBean
	private Fiscalite fiscalite;

	@Autowired
	private RemboursementVersements remboursement;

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
		return souscription(titulaire, montant, signeeLe, "PER-" + UUID.randomUUID().toString().substring(0, 8));
	}

	private String souscription(UUID titulaire, String montant, String signeeLe, String contrat) {
		return sql.queryForObject("insert into souscription.souscription (customer_id, produit, statut, montant, "
				+ "origine_fonds, numero_contrat, cree_le, signee_le) values (?, 'PER', 'SIGNEE', ?, 'REVENUS', ?, "
				+ "?::timestamptz, ?::timestamptz) returning id::text", String.class, titulaire, new BigDecimal(montant),
				contrat, signeeLe, signeeLe);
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

	// CU-569 : versement PER rejeté puis remboursé.

	private void solde(String euros) {
		sql.update("update compte set solde_centimes = ? where id = ?", new BigDecimal(euros).movePointRight(2).longValue(),
				compteId);
	}

	private long solde() {
		return sql.queryForObject("select solde_centimes from compte where id = ?", Long.class, compteId);
	}

	private void rembourser(Vue versement, String montant) {
		remboursement.rembourser(OrdresService.idOrdre(versement.id(), 0), versement.numeroContrat(),
				new BigDecimal(montant), "Support suspendu");
	}

	/** Rejet de l'un des ordres (un par support) du premier versement. */
	private void rembourserPremierVersement(int rang, String montant) {
		remboursement.rembourser(ordrePremierVersement(rang), per(), new BigDecimal(montant), "Support suspendu");
	}

	private UUID ordrePremierVersement(int rang) {
		return OrdresService.idOrdre(UUID.nameUUIDFromBytes(("souscription:" + per()).getBytes(StandardCharsets.UTF_8)),
				rang);
	}

	private void plafond(String plafond) {
		fiscalite.saisir(JETON, new Saisie(plafond, dateMetier.aujourdhui().getYear(), 30));
	}

	/** Montant d'origine, montant remboursé et parts de chaque versement de l'année, par ordre de signature. */
	private List<String> page() {
		return fiscalite.situation(JETON).versements().stream()
				.map(v -> v.montant().stripTrailingZeros().toPlainString() + " remb. "
						+ v.montantRembourse().stripTrailingZeros().toPlainString() + " : "
						+ v.partDeductible().stripTrailingZeros().toPlainString() + "/"
						+ v.partNonDeductible().stripTrailingZeros().toPlainString())
				.toList();
	}

	private void restant(String attendu) {
		assertThat(fiscalite.situation(JETON).plafondRestant()).isEqualByComparingTo(attendu);
	}

	/** Remboursé en entier : le plafond est libéré, les autres versements signés ne changent pas ; deux fois = une fois. */
	@Test
	void rembourseEnEntierLibereLePlafondSansRecalculerLesAutres() {
		solde("10000");
		plafond("5000");
		Vue a = verser(per(), "3000");
		verser(per(), "3000");
		assertThat(page()).containsExactly("3000 remb. 0 : 3000/0", "3000 remb. 0 : 2000/1000");

		rembourser(a, "3000");
		rembourser(a, "3000");
		reprise.executer();

		assertThat(page()).containsExactly("3000 remb. 3000 : 0/0", "3000 remb. 0 : 2000/1000");
		restant("3000");
		var vue = fiscalite.situation(JETON);
		assertThat(vue.totalDeductible()).isEqualByComparingTo("2000");
		assertThat(vue.economieEstimee()).isEqualByComparingTo("600");
		var confirmation = service.consulter(JETON, a.id()).estimationFiscale();
		assertThat(confirmation.montant()).isEqualByComparingTo("3000");
		assertThat(confirmation.partDeductible()).isZero();
		assertThat(confirmation.economieEstimee()).isZero();
		assertThat(solde()).isEqualTo(700_000L);
		// Le plafond libéré sert au versement suivant ; les parts de la signature restent en base.
		assertThat(verser(per(), "3500").estimationFiscale().partDeductible()).isEqualByComparingTo("3000");
		parts(enregistrement(a.id()), "3000", "0");
	}

	/** Premier versement réparti sur plusieurs supports : les remboursements partiels s'additionnent. */
	@Test
	void deuxRemboursementsPartielsDuPremierVersement() {
		plafond("5000");
		String id = souscription(cliente, "6000", dateMetier.maintenant().toOffsetDateTime().toString(), per());
		assertThat(reprise.executer()).isEqualTo(1);
		assertThat(page()).containsExactly("6000 remb. 0 : 5000/1000");

		rembourserPremierVersement(0, "600");
		assertThat(page()).containsExactly("6000 remb. 600 : 5000/400");
		restant("0");
		rembourserPremierVersement(1, "1400");

		assertThat(page()).containsExactly("6000 remb. 2000 : 4000/0");
		restant("1000");
		assertThat(fiscalite.lire(Origine.SOUSCRIPTION, id).orElseThrow().economieEstimee()).isEqualByComparingTo("1200");
	}

	@Test
	void rembourseInterrupteurEteintRattrapeAlActivation() {
		solde("10000");
		plafond("5000");
		Vue a = verser(per(), "3000");
		interrupteur(false);
		rembourser(a, "1000");
		assertThat(reprise.executer()).isZero();
		interrupteur(true);
		restant("2000");

		reprise.executer();

		assertThat(page()).containsExactly("3000 remb. 1000 : 2000/0");
		restant("3000");
	}

	/** Reprise CU-564 avant puis après le remboursement : même résultat. */
	@Test
	void repriseEtRemboursementDansLesDeuxOrdres() {
		solde("10000");
		plafond("5000");
		interrupteur(false);
		Vue rembourseAvant = verser(per(), "2000");
		rembourser(rembourseAvant, "500");
		interrupteur(true);
		assertThat(reprise.executer()).isEqualTo(1);
		interrupteur(false);
		Vue rembourseApres = verser(per(), "2000");
		interrupteur(true);
		assertThat(reprise.executer()).isEqualTo(1);

		rembourser(rembourseApres, "500");

		assertThat(page()).containsExactly("2000 remb. 500 : 1500/0", "2000 remb. 500 : 1500/0");
		restant("2000");
	}

	/** Question 3 du plan : B, repris plus tard, profite du plafond libéré seulement si A était remboursé avant sa signature. */
	@Test
	void versementReprisSelonLaDateDuRemboursement() {
		solde("20000");
		plafond("5000");
		interrupteur(false);
		Vue a = verser(per(), "3000");
		rembourser(a, "3000");
		Vue b = verser(per(), "3000");
		// L'heure métier est à la seconde : B est signé nettement après le remboursement.
		sql.update("update versement.versement_libre set signe_le = signe_le + interval '1 minute' where id = ?", b.id());
		interrupteur(true);
		reprise.executer();
		assertThat(page()).containsExactly("3000 remb. 3000 : 0/0", "3000 remb. 0 : 3000/0");
		restant("2000");
	}

	@Test
	void versementReprisRembourseApresLaSignatureDuSuivant() {
		solde("20000");
		plafond("5000");
		interrupteur(false);
		Vue a = verser(per(), "3000");
		verser(per(), "3000");
		interrupteur(true);

		// Le remboursement arrive avant le passage de la reprise : B est quand même calculé avant lui.
		rembourser(a, "3000");

		assertThat(page()).containsExactly("3000 remb. 3000 : 0/0", "3000 remb. 0 : 2000/1000");
		restant("3000");
	}

	/** Remboursement en échec : toujours compté. Ancien rejet remboursé à la main (REPRIS_D6) : comme remboursé. */
	@Test
	void echecToujoursCompteEtAncienRejetCommeRembourse() {
		solde("10000");
		plafond("5000");
		Vue a = verser(per(), "1000");
		sql.update("update compte set statut = 'CLOTURE' where id = ?", compteId);
		rembourser(a, "1000");
		sql.update("update compte set statut = 'ACTIF' where id = ?", compteId);
		reprise.executer();
		assertThat(page()).containsExactly("1000 remb. 0 : 1000/0");
		assertThat(solde()).isEqualTo(900_000L);

		String ancienne = souscription(cliente, "2000", dateMetier.aujourdhui().getYear() + "-01-02 10:00:00+01", per());
		sql.update("insert into versement.remboursement (ordre_id, numero_contrat, montant, statut, le) "
				+ "values (?, ?, 2000, 'REPRIS_D6', now())", ordrePremierVersement(0), per());
		reprise.executer();

		var estimation = fiscalite.lire(Origine.SOUSCRIPTION, ancienne).orElseThrow();
		assertThat(estimation.montant()).isEqualByComparingTo("2000");
		assertThat(estimation.partDeductible()).isZero();
		assertThat(estimation.partNonDeductible()).isZero();
		restant("4000");
	}

	/** Une erreur du calcul fiscal n'empêche ni n'annule le remboursement ; elle est rattrapée au passage suivant. */
	@Test
	void erreurFiscalePendantUnRemboursement() {
		solde("10000");
		plafond("5000");
		Vue a = verser(per(), "3000");
		doThrow(new IllegalStateException("base indisponible")).when(fiscalite).rembourser(any(), any(), any(), any());

		rembourser(a, "3000");

		assertThat(solde()).isEqualTo(1_000_000L);
		assertThat(sql.queryForObject("select statut from versement.remboursement where ordre_id = ?", String.class,
				OrdresService.idOrdre(a.id(), 0))).isEqualTo("REMBOURSE");
		restant("2000");
		reset(fiscalite);
		reprise.executer();
		restant("5000");
	}

	/** Versement de l'an dernier remboursé cette année : seule l'année du versement est corrigée. */
	@Test
	void rembourseLAnneeSuivante() {
		int annee = dateMetier.aujourdhui().getYear();
		sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, annee_plafond, tmi, saisie_le) "
				+ "values (?, 5000, ?, 30, ?::timestamptz)", cliente, annee - 1, (annee - 1) + "-01-15 10:00:00+01");
		plafond("4000");
		String id = souscription(cliente, "3000", (annee - 1) + "-12-30 10:00:00+01", per());
		reprise.executer();
		verser(per(), "500");

		rembourserPremierVersement(0, "1000");

		assertThat(ligneSouscription(id)).containsEntry("annee", annee - 1);
		assertThat(fiscalite.lire(Origine.SOUSCRIPTION, id).orElseThrow().partDeductible()).isEqualByComparingTo("2000");
		assertThat(page()).containsExactly("500 remb. 0 : 500/0");
		restant("3500");
	}

	@Test
	void plafondLibereEntreLeRecapitulatifEtLaSignature() {
		solde("10000");
		plafond("5000");
		Vue a = verser(per(), "3000");
		UUID b = UUID.randomUUID();
		service.saisir(JETON, new Demande(b, per(), new BigDecimal("3000")));
		service.envoyerCode(JETON, b);
		rembourser(a, "3000");

		assertThatThrownBy(() -> service.signer(JETON, b, CODE)).isInstanceOf(DemandeRefusee.class)
				.hasMessage(VersementsLibres.ESTIMATION_CHANGEE);

		assertThat(solde()).isEqualTo(1_000_000L);
		assertThat(service.consulter(JETON, b).estimationFiscale().partDeductible()).isEqualByComparingTo("3000");
	}

	@Test
	void assuranceVieRembourseeSansEffetFiscal() {
		plafond("5000");
		Vue av = verser("AV-FI" + suffixe, "100");

		rembourser(av, "100");

		assertThat(solde()).isEqualTo(100_000L);
		assertThat(lignes()).isZero();
		restant("5000");
	}

}
