package com.example.compteunique.profil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Import;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.Situation;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.profil.ProfilClientController.ProfilVue;
import com.example.compteunique.profil.ProfilClientController.Questionnaire;
import com.example.compteunique.profil.ProfilClientService.ProfilIncomplet;
import com.example.compteunique.profil.ProfilClientService.Statut;
import com.example.compteunique.profil.SituationFiscaleDuProfil.Affichee;

// CU-570 contre un vrai PostgreSQL : le profil validé et la situation fiscale sont enregistrés ensemble, ou pas du tout ;
// une situation fiscale illisible n'empêche pas de valider le profil.
@SpringBootTest(properties = "FONCTIONNALITE_SITUATION_FISCALE=true")
@Testcontainers
class ProfilSituationFiscaleIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-profil";
	private static final String NON_MISE_A_JOUR = "Votre situation fiscale n'a pas été mise à jour.";

	@Autowired
	private ProfilClientController routes;

	@Autowired
	private Fiscalite fiscalite;

	@Autowired
	private DossierService dossiers;

	@Autowired
	private IdentifiantConnexionService identifiants;

	@Autowired
	private CompteRepository comptesEnBase;

	@Autowired
	private DateMetier dateMetier;

	@Autowired
	private JdbcTemplate sql;

	@MockitoSpyBean
	private Fonctionnalites fonctionnalites;

	@MockitoBean
	private CompteService comptes;

	private UUID cliente;
	private int annee;

	@BeforeEach
	void cliente() {
		reset(fonctionnalites);
		annee = dateMetier.aujourdhui().getYear();
		String reference = UUID.randomUUID().toString();
		String suffixe = reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Profil" + suffixe, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				"PF" + suffixe, LocalDate.of(2034, 1, 1)));
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "100000, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero,
				identifiants.creer().getId());
		Long compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
	}

	private Reponses reponses(long plafond, int tmi, String statutMatrimonial) {
		return new Reponses(statutMatrimonial, "SALARIE", "DE_10K_A_100K", "LIVRETS", "RETRAITE", "PLUS_8_ANS", "ATTENDRE",
				"JUSQU_A_10", "AUCUNE", plafond, annee, tmi, annee + 20);
	}

	/** Situation en vigueur, telle que l'écran du profil vient de la lire. */
	private Affichee lue() {
		Situation s = fiscalite.situation(JETON).enVigueur();
		return new Affichee(s == null ? null : s.id());
	}

	private ProfilVue valider(long plafond, int tmi, Affichee affichee) {
		return routes.valider(JETON, new Questionnaire(reponses(plafond, tmi, "MARIE"), true, affichee)).getBody();
	}

	private void importer(String plafond, int tmi) {
		fiscalite.importer(JETON, new Import(plafond, annee, tmi, "TEXTE"));
	}

	/** Heure métier à la seconde : sans cela, deux actions du test auraient la même date (CU-576). */
	private void uneMinutePlusTard() {
		sql.update("update fiscalite.situation_fiscale set saisie_le = saisie_le - interval '1 minute' where customer_id = ?",
				cliente);
		sql.update("update profil_client.profil_kyc set valide_le = valide_le - interval '1 minute' where customer_id = ?",
				cliente);
	}

	private List<Map<String, Object>> lignes() {
		return sql.queryForList(
				"select plafond_euros, tmi, origine from fiscalite.situation_fiscale where customer_id = ? order by id", cliente);
	}

	private int versions() {
		return routes.versions(JETON).size();
	}

	private static BigDecimal euros(String montant) {
		return new BigDecimal(montant);
	}

	@Test
	@DisplayName("Valeur modifiée : TMI 30 % → 41 % dans le profil, 41 % en vigueur et 30 % dans l'historique")
	void valeurModifiee() {
		importer("4710.60", 30);
		uneMinutePlusTard();

		assertThat(valider(4710, 41, lue()).information()).isNull();

		assertThat(fiscalite.situation(JETON).historique()).extracting(Situation::tmi).containsExactly(41, 30);
		assertThat(fiscalite.situation(JETON).enVigueur().origine()).isEqualTo("SAISIE");
		// Le plafond n'a pas été modifié : ses centimes sont conservés.
		assertThat(lignes()).extracting(l -> l.get("plafond_euros")).containsExactly(euros("4710.60"), euros("4710.60"));
		assertThat(versions()).isEqualTo(1);
	}

	@Test
	@DisplayName("Valeurs inchangées (4 710,60 € affiché 4 710 €) : aucune ligne ajoutée, même validé deux fois")
	void valeursInchangees() {
		importer("4710.60", 30);
		Affichee affichee = lue();

		valider(4710, 30, affichee);
		valider(4710, 30, affichee);

		assertThat(lignes()).hasSize(1);
		assertThat(fiscalite.situation(JETON).historique()).hasSize(1);
		valider(4711, 30, affichee);
		assertThat(lignes()).extracting(l -> l.get("plafond_euros")).containsExactly(euros("4710.60"), euros("4711.00"));
	}

	@Test
	@DisplayName("Avis à 4 710 €, profil validé sans changement, puis avis à 6 000 € : deux lignes dans l'historique")
	void ligneDuQuestionnaireMasquee() {
		importer("4710", 30);
		uneMinutePlusTard();
		valider(4710, 30, lue());
		uneMinutePlusTard();
		importer("6000", 30);

		assertThat(fiscalite.situation(JETON).historique()).extracting(Situation::plafondEuros)
				.containsExactly(euros("6000.00"), euros("4710.00"));
	}

	@Test
	@DisplayName("Profil refusé : ni profil, ni situation fiscale")
	void profilRefuse() {
		importer("4710", 30);
		Questionnaire incomplet = new Questionnaire(reponses(4710, 41, null), true, lue());

		assertThatThrownBy(() -> routes.valider(JETON, incomplet)).isInstanceOf(ProfilIncomplet.class);

		assertThat(lignes()).hasSize(1);
		assertThat(versions()).isZero();
	}

	@Test
	@DisplayName("Import sans validation : statut, date et versions du profil inchangés")
	void importSansValidation() {
		valider(3000, 30, lue());
		var avant = routes.etat(JETON);

		importer("4710", 30);

		assertThat(routes.etat(JETON)).isEqualTo(avant);
		assertThat(routes.etat(JETON).statut()).isEqualTo(Statut.VALIDE);
		assertThat(versions()).isEqualTo(1);
	}

	@Test
	@DisplayName("Sans situation fiscale enregistrée : aucune ligne ajoutée, le questionnaire reste la valeur par défaut")
	void sansSituationFiscale() {
		assertThat(valider(3000, 30, lue()).information()).isNull();
		uneMinutePlusTard();
		assertThat(valider(5000, 41, lue()).information()).isNull();

		assertThat(lignes()).isEmpty();
		assertThat(fiscalite.situation(JETON).enVigueur().plafondEuros()).isEqualByComparingTo("5000");
		// CU-576 : l'ancienne version reste dans l'historique.
		assertThat(fiscalite.situation(JETON).historique()).extracting(Situation::plafondEuros)
				.containsExactly(euros("5000.00"), euros("3000.00"));
		assertThat(versions()).isEqualTo(2);
	}

	@Test
	@DisplayName("CU-576 : questionnaire à 5 000 €, avis à 4 710 €, retour à 5 000 € par le profil : trois lignes")
	void retourAuPremierPlafond() {
		valider(5000, 30, lue());
		uneMinutePlusTard();
		importer("4710", 30);
		uneMinutePlusTard();
		valider(5000, 30, lue());

		assertThat(fiscalite.situation(JETON).historique()).extracting(Situation::plafondEuros, Situation::origine)
				.containsExactly(tuple(euros("5000.00"), "SAISIE"), tuple(euros("4710.00"), "AVIS_IMPOSITION"),
						tuple(euros("5000.00"), "QUESTIONNAIRE"));
	}

	@Test
	@DisplayName("Avis importé depuis l'ouverture du profil : refus, rien n'est enregistré ; accepté si les valeurs sont les mêmes")
	void situationChangeeDepuisLOuverture() {
		Affichee aucune = lue();
		importer("4710", 30);
		Affichee ancienne = lue();
		importer("6000", 30);

		for (Affichee perimee : new Affichee[] { aucune, ancienne }) {
			assertThatThrownBy(() -> valider(4710, 30, perimee)).isInstanceOfSatisfying(DemandeRefusee.class, refus -> {
				assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
				assertThat(refus).hasMessage("Votre situation fiscale a changé depuis l'ouverture de cette page. "
						+ "Vérifiez les valeurs, puis validez à nouveau.");
			});
		}
		assertThat(versions()).isZero();
		assertThat(lignes()).hasSize(2);

		valider(6000, 30, ancienne);
		assertThat(versions()).isEqualTo(1);
		assertThat(lignes()).hasSize(2);
	}

	@Test
	@DisplayName("Écran qui n'a pas pu lire la situation : profil validé seul, avec le message si les valeurs diffèrent")
	void situationNonLueParLEcran() {
		importer("4710", 30);

		assertThat(valider(3000, 11, null).information()).isEqualTo(NON_MISE_A_JOUR);
		assertThat(valider(4710, 30, null).information()).isNull();

		assertThat(lignes()).hasSize(1);
		assertThat(versions()).isEqualTo(2);
	}

	@Test
	@DisplayName("Interrupteur désactivé : profil validé comme avant, situation fiscale inchangée, aucun message")
	void interrupteurDesactive() {
		importer("4710", 30);
		Map<String, Boolean> etats = new HashMap<>(fonctionnalites.etats());
		etats.put(Fiscalite.INTERRUPTEUR, false);
		doReturn(etats).when(fonctionnalites).etats();

		assertThat(valider(3000, 11, null).information()).isNull();

		assertThat(lignes()).hasSize(1);
		assertThat(versions()).isEqualTo(1);
	}

	@Test
	@DisplayName("Base en erreur à la lecture de la situation : le profil est quand même enregistré, avec le message")
	void situationIllisibleEnBase() {
		importer("4710", 30);
		Affichee affichee = lue();
		sql.execute("alter table fiscalite.situation_fiscale rename to situation_fiscale_absente");
		try {
			assertThat(valider(5000, 41, affichee).information()).isEqualTo(NON_MISE_A_JOUR);
		} finally {
			sql.execute("alter table fiscalite.situation_fiscale_absente rename to situation_fiscale");
		}

		assertThat(versions()).isEqualTo(1);
		assertThat(routes.etat(JETON).statut()).isEqualTo(Statut.VALIDE);
		assertThat(lignes()).hasSize(1);
	}

	@Test
	@DisplayName("CU-576 : saisies ou questionnaires illisibles : une erreur, jamais un historique incomplet")
	void historiqueIllisible() {
		valider(5000, 30, null);
		importer("4710", 30);
		int completes = fiscalite.situation(JETON).historique().size();
		for (String table : List.of("fiscalite.situation_fiscale", "profil_client.profil_client")) {
			String absente = table.substring(table.indexOf('.') + 1) + "_absente";
			sql.execute("alter table " + table + " rename to " + absente);
			try {
				assertThatThrownBy(() -> fiscalite.situation(JETON)).isInstanceOf(DataAccessException.class);
			} finally {
				sql.execute("alter table " + table.substring(0, table.indexOf('.') + 1) + absente + " rename to "
						+ table.substring(table.indexOf('.') + 1));
			}
		}
		assertThat(fiscalite.situation(JETON).historique()).hasSize(completes);
	}

	@Test
	@DisplayName("Base en erreur à l'ajout de la ligne : ni profil, ni consentement, ni situation fiscale")
	void ajoutRefuseParLaBase() {
		fiscalite.saisir(JETON, new Saisie("4710", annee, 30));
		Affichee affichee = lue();
		sql.execute("alter table fiscalite.situation_fiscale add constraint test_ajout check (tmi <> 45) not valid");
		try {
			assertThatThrownBy(() -> valider(4710, 45, affichee)).isInstanceOf(DataAccessException.class);
		} finally {
			sql.execute("alter table fiscalite.situation_fiscale drop constraint test_ajout");
		}

		assertThat(versions()).isZero();
		assertThat(sql.queryForObject("select count(*) from profil_client.consentement where customer_id = ?", Integer.class,
				cliente)).isZero();
		assertThat(lignes()).hasSize(1);
	}

}
