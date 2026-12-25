package com.example.compteunique.patrimoine;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.patrimoine.Patrimoine.Vue;
import com.example.compteunique.recette.ClientesDeTest;

// CU-356 sc. 2 et isolement des clientes, contre un vrai PostgreSQL : le compte courant de Mon patrimoine a le solde de
// la page du compte, et chaque cliente ne voit que ses propres produits.
@SpringBootTest(properties = "app.fonctionnalites.patrimoine=true")
@Testcontainers
class PatrimoineIT {

	/** Mot de passe propre à cette exécution, jamais écrit. */
	private static final String SECRET = "Aa1!" + UUID.randomUUID();

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ClientesDeTest clientes;
	@Autowired
	private ConnexionService connexion;
	@Autowired
	private CompteService comptes;
	@Autowired
	private Patrimoine patrimoine;
	@Autowired
	private JdbcTemplate base;

	private String connecter() {
		return connexion.connecter(clientes.creer("EQUILIBRE", SECRET, SECRET, null).identifiant(), SECRET, "127.0.0.1")
				.jetonSession();
	}

	@Test
	@DisplayName("Deux clientes : chacune voit son seul compte courant, au solde de la page de son compte")
	void chacuneSonPatrimoine() {
		String marie = connecter();
		String jeanne = connecter();
		base.update("update compte set solde_centimes = 124050 where id = ?", comptes.compteCourant(jeanne).getId());

		Vue vueMarie = patrimoine.lire(marie);
		Vue vueJeanne = patrimoine.lire(jeanne);

		assertThat(vueMarie.rubriques().get(0).produits()).singleElement().satisfies(p -> {
			assertThat(p.id()).isEqualTo(String.valueOf(comptes.compteCourant(marie).getId()));
			assertThat(p.montant()).isEqualByComparingTo(
					BigDecimal.valueOf(comptes.compteCourant(marie).getSoldeCentimes(), 2));
		});
		assertThat(vueJeanne.rubriques().get(0).produits()).singleElement().satisfies(p -> {
			assertThat(p.id()).isEqualTo(String.valueOf(comptes.compteCourant(jeanne).getId()));
			assertThat(p.montant()).isEqualByComparingTo("1240.50");
		});
		assertThat(vueMarie.rubriques()).allSatisfy(r -> assertThat(r.disponible()).isTrue());
		assertThat(vueMarie.totaux().net()).isEqualByComparingTo("5000.00");
		assertThat(vueJeanne.totaux().net()).isEqualByComparingTo("1240.50");
	}

}
