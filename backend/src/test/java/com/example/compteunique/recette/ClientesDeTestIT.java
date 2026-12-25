package com.example.compteunique.recette;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.connexion.MotDePasseNonConformeException;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.recette.ClientesDeTest.ClienteDeTest;

// Outil « Créer une cliente de test » contre un vrai PostgreSQL : elle peut se connecter et souscrire.
@SpringBootTest
@Testcontainers
class ClientesDeTestIT {

	/** Mot de passe propre à cette exécution, jamais écrit. */
	private static final String SECRET = "Aa1!" + UUID.randomUUID();

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ClientesDeTest outil;
	@Autowired
	private ConnexionService connexion;
	@Autowired
	private CompteService comptes;
	@Autowired
	private ProfilClientService profils;
	@Autowired
	private ModeDeGestion gestion;
	@Autowired
	private JdbcTemplate base;

	@ParameterizedTest
	@ValueSource(strings = { "PRUDENT", "EQUILIBRE", "DYNAMIQUE" })
	@DisplayName("Cliente prête à souscrire : connexion, 5 000 €, profil choisi, aucun contrat, journal sans mot de passe")
	void creer(String profil) {
		ClienteDeTest cliente = outil.creer(profil, SECRET, SECRET, null);

		assertThat(cliente.identifiant()).matches("\\d{8}");
		String jeton = connexion.connecter(cliente.identifiant(), SECRET, "127.0.0.1").jetonSession();
		var compte = comptes.compteCourant(jeton);
		assertThat(compte.getSoldeCentimes()).isEqualTo(500_000);
		assertThat(compte.isActif()).isTrue();
		assertThat(profils.profilValide(compte.getCustomerId())).get()
				.satisfies(p -> assertThat(p.getProfilInvestisseur()).isEqualTo(profil));
		for (Produit produit : Produit.values()) {
			assertThat(gestion.contratsDe(compte.getCustomerId())).noneMatch(c -> c.produit() == produit);
		}
		assertThat(base.queryForList("select objet || coalesce(avant, '') || apres from recette.modification"
				+ " where page = '/test/clientes'", String.class)).isNotEmpty().allSatisfy(l -> assertThat(l)
						.doesNotContain(SECRET).doesNotContain(cliente.identifiant()));
	}

	@Test
	@DisplayName("CU-619 : date de naissance choisie enregistrée en base, deux fois la même sans doublon ; absente du journal de test")
	void dateDeNaissance() {
		LocalDate choisie = LocalDate.of(1987, 4, 1);
		outil.creer("PRUDENT", SECRET, SECRET, choisie);
		outil.creer("PRUDENT", SECRET, SECRET, choisie);
		assertThat(base.queryForObject("select count(*) from dossier where date_naissance = '1987-04-01'", Integer.class))
				.isEqualTo(2);
		assertThat(base.queryForList("select objet || coalesce(avant, '') || apres from recette.modification", String.class))
				.isNotEmpty().allSatisfy(l -> assertThat(l).doesNotContain("1987"));
	}

	@Test
	@DisplayName("Mot de passe refusé, confirmation différente ou profil inconnu : rien n'est enregistré")
	void refus() {
		Integer avant = base.queryForObject("select count(*) from dossier", Integer.class);

		assertThatThrownBy(() -> outil.creer("PRUDENT", "court", "court", null))
				.isInstanceOf(MotDePasseNonConformeException.class);
		assertThatThrownBy(() -> outil.creer("PRUDENT", SECRET, SECRET + "x", null))
				.isInstanceOf(MotDePasseNonConformeException.class);
		assertThatThrownBy(() -> outil.creer("INCONNU", SECRET, SECRET, null)).hasMessageContaining("Choisissez un profil");
		assertThatThrownBy(() -> outil.creer(null, SECRET, SECRET, null)).hasMessageContaining("Choisissez un profil");

		assertThat(base.queryForObject("select count(*) from dossier", Integer.class)).isEqualTo(avant);
	}

}
