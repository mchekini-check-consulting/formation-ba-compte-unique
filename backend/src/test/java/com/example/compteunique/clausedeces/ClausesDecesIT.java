package com.example.compteunique.clausedeces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
import com.example.compteunique.clausedeces.ClausesDeces.Demande;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.connexion.IdentifiantConnexion;
import com.example.compteunique.connexion.IdentifiantConnexionService;

// CU-343 / CU-620 contre un vrai PostgreSQL : migration conforme aux entités, tout ou rien, double clic, deux onglets,
// noms jamais signés effacés. Session et SMS simulés.
@SpringBootTest(properties = { "FONCTIONNALITE_BENEFICIAIRES_DECES=true", "app.test.ordres-simules=true",
		"app.clauses-deces.abandon-ms=1000000000" })
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class ClausesDecesIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-it";
	private static final String CODE = "123456";
	private static final List<Beneficiaire> DEUX = List.of(
			new Beneficiaire("Martin", "Zoé", LocalDate.of(2010, 5, 1), new BigDecimal("60")),
			new Beneficiaire("Durand", "Paul", LocalDate.of(2012, 3, 9), new BigDecimal("40")));

	@Autowired
	private ClausesDeces service;
	@Autowired
	private AcceptationTest acceptation;
	@Autowired
	private ModeDeGestion gestion;
	@Autowired
	private DossierService dossiers;
	@Autowired
	private IdentifiantConnexionService identifiants;
	@Autowired
	private CompteRepository comptesEnBase;
	@Autowired
	private JdbcTemplate sql;

	@MockitoBean
	private CompteService comptes;
	@MockitoBean
	private CodesSms codes;
	@MockitoSpyBean
	private MesDocuments documents;

	private UUID cliente;
	private String av;
	private String per;

	/** Cliente avec une assurance vie et un PER de test, sans souscription. */
	@BeforeEach
	void cliente() {
		String reference = UUID.randomUUID().toString();
		String suffixe = reference.substring(0, 8).toUpperCase();
		String piece = "IT" + reference.substring(0, 6).toUpperCase();
		dossiers.renseignerIdentite(reference, new IdentiteRequete("Mme", "Clause" + piece, null, "Léa",
				LocalDate.of(1985, 3, 2), "Paris", PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null,
				"75001", "Paris", "France", "test@exemple.fr", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				piece, LocalDate.of(2034, 1, 1)));
		IdentifiantConnexion identifiant = identifiants.creer();
		Long dossierId = sql.queryForObject("select id from dossier where reference = ?", Long.class, reference);
		cliente = UUID.randomUUID();
		String numero = String.format("%011d", dossierId);
		sql.update("insert into compte (dossier_id, customer_id, iban, numero_compte, statut, ouvert_le, "
				+ "identifiant_connexion_id, solde_centimes, solde_mis_a_jour_le) values (?, ?, ?, ?, 'ACTIF', now(), ?, "
				+ "0, now())", dossierId, cliente, "FR769999900001" + numero + "00", numero, identifiant.getId());
		Long compteId = sql.queryForObject("select id from compte where customer_id = ?", Long.class, cliente);
		when(comptes.compteCourant(JETON)).thenAnswer(appel -> comptesEnBase.findById(compteId).orElseThrow());
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		av = "AV-TEST-" + suffixe;
		per = "PER-TEST-" + suffixe;
		gestion.initialiser(av, cliente, Produit.AV, null, "EQUILIBRE");
		gestion.initialiser(per, cliente, Produit.PER, null, "EQUILIBRE");
	}

	private Demande aSigner(String contrat, int versionVue, TypeClause type, List<Beneficiaire> beneficiaires) {
		Demande demande = new Demande(UUID.randomUUID(), contrat, versionVue, type, beneficiaires);
		service.saisir(JETON, demande);
		service.envoyerCode(JETON, demande.id());
		return demande;
	}

	private long compter(String requete, Object... valeurs) {
		return sql.queryForObject(requete, Long.class, valeurs);
	}

	private long versions(String contrat) {
		return compter("select count(*) from clause_deces.clause where numero_contrat = ?", contrat);
	}

	private long documents() {
		return sql.queryForList("select 1 from document_signe where customer_id = ? "
				+ "and type = 'CLAUSE_BENEFICIAIRES_DECES'", cliente).size();
	}

	private long personnesSaisies(Demande demande) {
		return compter("select count(*) from clause_deces.beneficiaire_demande where demande_id = ?", demande.id());
	}

	@Test
	@DisplayName("Contrat sans souscription : aucun bénéficiaire, puis deux versions signées, historique et documents ; "
			+ "l'autre contrat n'est pas modifié")
	void deuxVersions() {
		assertThat(service.consulter(JETON, per).enVigueur().type()).isEqualTo(TypeClause.AUCUN);
		service.signer(JETON, aSigner(per, 1, TypeClause.NOMMEE, DEUX).id(), CODE);
		service.signer(JETON, aSigner(per, 2, TypeClause.STANDARD, List.of()).id(), CODE);

		var page = service.consulter(JETON, per);
		assertThat(page.enVigueur().type()).isEqualTo(TypeClause.STANDARD);
		assertThat(page.enVigueur().fin()).isNull();
		assertThat(page.historique()).extracting(ClausesDeces.ClauseVue::version).containsExactly(2, 1);
		assertThat(page.historique()).allSatisfy(v -> assertThat(v.fin()).isNotNull());
		assertThat(page.historique().getFirst().beneficiaires()).extracting(ClausesDeces.BeneficiaireVue::nom)
				.containsExactly("Martin", "Durand");
		assertThat(documents()).isEqualTo(2);
		assertThat(service.consulter(JETON, av).enVigueur().type()).isEqualTo(TypeClause.AUCUN);
		assertThat(versions(av)).isZero();
	}

	@Test
	@DisplayName("Règle 14 : saisie, refus, code faux, signature, panne, acceptation et consultation : aucun nom, prénom ni date "
			+ "de naissance de bénéficiaire dans les logs")
	void aucuneDonneeDansLesLogs(CapturedOutput logs) {
		List<Beneficiaire> personnes = List.of(
				new Beneficiaire("Zyxelbert", "Quonrade", LocalDate.of(2010, 5, 17), new BigDecimal("60")),
				new Beneficiaire("Wolfrenic", "Yspadine", LocalDate.of(2012, 3, 19), new BigDecimal("40")));
		assertThatThrownBy(() -> service.saisir(JETON, new Demande(UUID.randomUUID(), av, 1, TypeClause.NOMMEE,
				List.of(personnes.getFirst(), personnes.getFirst())))).isInstanceOf(DemandeRefusee.class);
		Demande demande = aSigner(av, 1, TypeClause.NOMMEE, personnes);
		assertThatThrownBy(() -> service.signer(JETON, demande.id(), "000000")).isInstanceOf(DemandeRefusee.class);
		service.signer(JETON, demande.id(), CODE);
		acceptation.choisir(av, 1, true);
		service.consulter(JETON, av);
		Demande enPanne = aSigner(per, 1, TypeClause.NOMMEE, personnes);
		doThrow(new IllegalStateException("panne")).when(documents).conserver(any(), any());
		assertThatThrownBy(() -> service.signer(JETON, enPanne.id(), CODE)).isInstanceOf(IllegalStateException.class);

		// Les lignes attendues sont bien là : l'absence des noms n'est pas due à des logs vides.
		assertThat(logs.getAll()).contains("clause bénéficiaire signée", "clause bénéficiaire refusée", av)
				.doesNotContainIgnoringCase("Zyxelbert").doesNotContainIgnoringCase("Quonrade")
				.doesNotContainIgnoringCase("Wolfrenic").doesNotContainIgnoringCase("Yspadine")
				.doesNotContain("2010-05-17", "17/05/2010", "2012-03-19", "19/03/2012");
	}

	@Test
	@DisplayName("Panne à l'enregistrement du document : ni nouvelle clause ni document, la demande reste à signer")
	void toutOuRien() {
		Demande demande = aSigner(av, 1, TypeClause.NOMMEE, DEUX);
		doThrow(new IllegalStateException("panne")).when(documents).conserver(any(), any());

		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).isInstanceOf(IllegalStateException.class);

		assertThat(versions(av)).isZero();
		assertThat(documents()).isZero();
		assertThat(sql.queryForObject("select statut from clause_deces.demande where id = ?", String.class, demande.id()))
				.isEqualTo("A_SIGNER");
	}

	@Test
	@DisplayName("Double clic sur « Signer » : une seule version, un seul document")
	void doubleClic() {
		Demande demande = aSigner(av, 1, TypeClause.NOMMEE, DEUX);

		List<CompletableFuture<ClausesDeces.Vue>> clics = Stream.generate(
				() -> CompletableFuture.supplyAsync(() -> service.signer(JETON, demande.id(), CODE))).limit(2).toList();

		assertThat(clics).allSatisfy(c -> assertThat(c.join().statut()).isEqualTo(DemandeClause.Statut.SIGNE));
		assertThat(versions(av)).isEqualTo(2);
		assertThat(documents()).isEqualTo(1);
	}

	@Test
	@DisplayName("Deux onglets signés au même moment : une seule clause passe, l'autre est refusée et ses noms effacés")
	void deuxOnglets() {
		List<Demande> demandes = List.of(aSigner(av, 1, TypeClause.NOMMEE, DEUX),
				aSigner(av, 1, TypeClause.NOMMEE, List.of(new Beneficiaire("Petit", "Ana", LocalDate.of(2001, 1, 1),
						new BigDecimal("100")))));

		List<String> resultats = demandes.stream().map(d -> CompletableFuture.supplyAsync(() -> {
			try {
				return service.signer(JETON, d.id(), CODE).statut().name();
			} catch (DemandeRefusee refus) {
				return refus.getMessage();
			}
		})).toList().stream().map(CompletableFuture::join).toList();

		assertThat(resultats).containsExactlyInAnyOrder("SIGNE", ClausesDeces.CHANGEE);
		assertThat(versions(av)).isEqualTo(2);
		assertThat(documents()).isEqualTo(1);
		assertThat(personnesSaisies(demandes.get(resultats.indexOf(ClausesDeces.CHANGEE)))).isZero();
	}

	@Test
	@DisplayName("Trois codes faux : bloquée, ancienne clause en vigueur, noms effacés, preuves gardées sans le code")
	void troisCodesFaux() {
		Demande demande = aSigner(av, 1, TypeClause.NOMMEE, DEUX);
		for (int i = 0; i < 3; i++) {
			assertThatThrownBy(() -> service.signer(JETON, demande.id(), "000000")).isInstanceOf(DemandeRefusee.class);
		}
		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).isInstanceOfSatisfying(DemandeRefusee.class,
				refus -> assertThat(refus.getStatut()).isEqualTo(HttpStatus.LOCKED));

		assertThat(service.consulter(JETON, av).enVigueur().type()).isEqualTo(TypeClause.AUCUN);
		assertThat(personnesSaisies(demande)).isZero();
		assertThat(sql.queryForList("select resultat from clause_deces.signature where demande_id = ? order by id",
				String.class, demande.id())).containsExactly("CODE_ENVOYE", "INCORRECT", "INCORRECT", "BLOQUE", "ABANDONNE");
	}

	@Test
	@DisplayName("Code expiré : abandonnée par la tâche de chaque minute, noms effacés, ancienne clause en vigueur")
	void codeExpire() {
		Demande demande = aSigner(av, 1, TypeClause.NOMMEE, DEUX);
		sql.update("update clause_deces.demande set code_envoye_le = code_envoye_le - interval '6 minutes' where id = ?",
				demande.id());

		service.abandonnerLesCodesExpires();

		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).hasMessage(ClausesDeces.ABANDON);
		assertThat(personnesSaisies(demande)).isZero();
		assertThat(versions(av)).isZero();
	}

	@Test
	@DisplayName("Saisie corrigée avant la signature : les nouvelles personnes remplacent les anciennes")
	void saisieCorrigee() {
		Demande demande = aSigner(av, 1, TypeClause.NOMMEE, DEUX);
		service.saisir(JETON, new Demande(demande.id(), av, 1, TypeClause.NOMMEE,
				List.of(new Beneficiaire("Petit", "Ana", LocalDate.of(2001, 1, 1), new BigDecimal("100")))));
		assertThat(personnesSaisies(demande)).isEqualTo(1);
		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).hasMessage(ClausesDeces.CODE_REQUIS);
	}

	@Test
	@DisplayName("Acceptation marquée après l'envoi du code : signature refusée ; annulée, une nouvelle demande passe")
	void clauseAcceptee() {
		service.signer(JETON, aSigner(av, 1, TypeClause.NOMMEE, DEUX).id(), CODE);
		Demande demande = aSigner(av, 2, TypeClause.AUCUN, List.of());
		acceptation.choisir(av, 1, true);

		assertThatThrownBy(() -> service.signer(JETON, demande.id(), CODE)).hasMessage(ClausesDeces.ACCEPTEE);
		assertThat(service.consulter(JETON, av).nonModifiable()).isEqualTo(ClausesDeces.ACCEPTEE);

		acceptation.choisir(av, 1, false);
		service.signer(JETON, aSigner(av, 2, TypeClause.AUCUN, List.of()).id(), CODE);
		assertThat(versions(av)).isEqualTo(3);
	}

	@Test
	@DisplayName("Contrat d'une autre cliente, inconnu ou vide : refus 403 à la consultation et à la saisie")
	void autreCliente() {
		String autre = "AV-AUTRE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		gestion.initialiser(autre, UUID.randomUUID(), Produit.AV, null, "EQUILIBRE");
		for (String numero : new String[] { autre, "AV-INCONNU", "" }) {
			Demande demande = new Demande(UUID.randomUUID(), numero, 1, TypeClause.STANDARD, List.of());
			Stream.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(() -> service.consulter(JETON, numero),
					() -> service.saisir(JETON, demande))
					.forEach(appel -> assertThatThrownBy(appel).isInstanceOfSatisfying(DemandeRefusee.class,
							refus -> assertThat(refus.getStatut()).isEqualTo(HttpStatus.FORBIDDEN)));
		}
	}

}
