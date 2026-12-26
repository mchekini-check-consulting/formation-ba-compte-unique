package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.patrimoine.MesComptes.Carte;
import com.example.compteunique.patrimoine.MesComptes.Vue;
import com.example.compteunique.recette.ClientesDeTest;
import com.example.compteunique.registre.MouvementRegistre.Operation;
import com.example.compteunique.registre.MouvementRegistre.Sens;
import com.example.compteunique.registre.MouvementRegistre.Type;
import com.example.compteunique.registre.Registre;

import jakarta.servlet.http.Cookie;

// CU-709 contre un vrai PostgreSQL, « Mon patrimoine » désactivé : une vraie erreur de base sur un contrat ne touche que
// sa carte, chaque cliente ne voit que ses comptes, et aucun montant ni numéro n'arrive dans les logs.
@SpringBootTest(properties = "app.fonctionnalites.patrimoine=false")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Testcontainers
class MesComptesIT {

	/** Mot de passe propre à cette exécution, jamais écrit. */
	private static final String SECRET = "Aa1!" + UUID.randomUUID();

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc http;
	@Autowired
	private ClientesDeTest clientes;
	@Autowired
	private ConnexionService connexion;
	@Autowired
	private CompteService comptes;
	@Autowired
	private ModeDeGestion gestion;
	@Autowired
	private Registre registre;
	@Autowired
	private MesComptes mesComptes;
	@Autowired
	private JdbcTemplate base;

	private String connecter() {
		return connexion.connecter(clientes.creer("EQUILIBRE", SECRET, SECRET, null).identifiant(), SECRET, "127.0.0.1")
				.jetonSession();
	}

	private void contrat(String jeton, String numero, CatalogueService.Produit produit, String montant) {
		gestion.initialiser(numero, comptes.compteCourant(jeton).getCustomerId(), produit, 2050, "EQUILIBRE");
		LocalDate hier = LocalDate.now().minusDays(1);
		registre.enregistrerOrdreExecute(UUID.randomUUID(), hier, new Operation(numero, FondsEuros.CODE, Type.VERSEMENT,
				Sens.ACHAT, null, null, new BigDecimal(montant), hier));
	}

	private void livretA(String jeton, String numero, long centimes) {
		Compte c = comptes.compteCourant(jeton);
		Long demande = base.queryForObject("""
				insert into demande_livret_a (reference, dossier_id, customer_id, statut, attestation_le,
				    partage_detail_autorise, choix_partage_le, creee_le)
				values (?, ?, ?, 'SIGNEE', now(), true, now(), now()) returning id""", Long.class,
				"D-" + numero, c.getDossierId(), c.getCustomerId());
		base.update("""
				insert into livret_a (numero, customer_id, demande_id, compte_debit_id, solde_centimes, convention_version,
				    convention_empreinte, ouvert_le, solde_mis_a_jour_le) values (?, ?, ?, ?, ?, 'v', 'e', now(), now())""",
				numero, c.getCustomerId(), demande, c.getId(), centimes);
	}

	private MockHttpServletResponse lire(String jeton) throws Exception {
		return http.perform(get("/mes-comptes").cookie(new Cookie(ConnexionController.COOKIE_SESSION, jeton))).andReturn()
				.getResponse();
	}

	private static BigDecimal montant(Vue vue, String id) {
		return vue.cartes().stream().filter(c -> c.id().equals(id)).findFirst().map(Carte::montant).orElse(null);
	}

	@Test
	@DisplayName("Règle 7 : deux clientes, chacune voit seulement ses comptes ; 401 sans session")
	void deuxClientes() throws Exception {
		String marie = connecter();
		String jeanne = connecter();
		livretA(marie, "LA-MARIE", 400_000);
		contrat(marie, "AV-MARIE", CatalogueService.Produit.AV, "250");
		contrat(jeanne, "PER-JEANNE", CatalogueService.Produit.PER, "300");

		assertThat(lire(marie).getContentAsString()).contains("LA-MARIE", "AV-MARIE").doesNotContain("PER-JEANNE");
		assertThat(lire(jeanne).getContentAsString()).contains("PER-JEANNE").doesNotContain("LA-MARIE", "AV-MARIE");
		assertThat(mesComptes.lire(jeanne).cartes()).extracting(Carte::type).containsExactly(TypeProduit.COMPTE_COURANT,
				TypeProduit.PER);
		assertThat(lire("jeton-inconnu").getStatus()).isEqualTo(401);
		assertThat(http.perform(get("/patrimoine").cookie(new Cookie(ConnexionController.COOKIE_SESSION, marie)))
				.andReturn().getResponse().getStatus()).as("Mon patrimoine désactivé").isEqualTo(404);
	}

	@Test
	@DisplayName("Précision 1 et 6 : vraie erreur de base sur un contrat, les autres cartes gardent leur montant ; logs sans numéro ni montant")
	void erreurDeBaseSurUnContrat(CapturedOutput journal) throws Exception {
		String jeton = connecter();
		livretA(jeton, "LA-LISIBLE", 7_654_321);
		contrat(jeton, "AV-ILLISIBLE", CatalogueService.Produit.AV, "98765.43");
		contrat(jeton, "AV-LISIBLE", CatalogueService.Produit.AV, "87654.32");
		contrat(jeton, "PER-LISIBLE", CatalogueService.Produit.PER, "300");
		// La lecture des mouvements d'un seul contrat échoue dans PostgreSQL (division par zéro).
		base.execute("alter table registre.mouvement rename to mouvement_reel");
		try {
			String colonnes = String.join(", ", base.queryForList("""
					select case column_name when 'montant' then
					    'montant / (case when numero_contrat = ''AV-ILLISIBLE'' then 0 else 1 end) as montant'
					    else column_name::text end
					from information_schema.columns
					where table_schema = 'registre' and table_name = 'mouvement_reel' order by ordinal_position""",
					String.class));
			base.execute("create view registre.mouvement as select " + colonnes + " from registre.mouvement_reel");
			assertThatThrownBy(() -> registre.positions("AV-ILLISIBLE")).isInstanceOf(DataAccessException.class);
			int avant = journal.getAll().length();

			assertThat(lire(jeton).getStatus()).isEqualTo(200);

			String lignes = journal.getAll().substring(avant);
			assertThat(lignes).contains("mes comptes : contrat indisponible").doesNotContain("ILLISIBLE", "AV-LISIBLE",
					"PER-LISIBLE", "LA-LISIBLE", "98765", "87654", "76543", "7654321");
			Vue vue = mesComptes.lire(jeton);
			assertThat(vue.cartes()).hasSize(5);
			assertThat(montant(vue, "AV-ILLISIBLE")).isNull();
			assertThat(montant(vue, "AV-LISIBLE")).isEqualByComparingTo("87654.32");
			assertThat(montant(vue, "PER-LISIBLE")).isEqualByComparingTo("300");
			assertThat(montant(vue, "LA-LISIBLE")).isEqualByComparingTo("76543.21");
			assertThat(vue.cartes().get(0).montant()).isEqualByComparingTo("5000");
		} finally {
			base.execute("drop view if exists registre.mouvement");
			base.execute("alter table registre.mouvement_reel rename to mouvement");
		}
		assertThat(montant(mesComptes.lire(jeton), "AV-ILLISIBLE")).isEqualByComparingTo("98765.43");
	}

}
