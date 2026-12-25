package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// CU-705 / CU-706 contre un vrai PostgreSQL : V84 sur une base qui contient déjà un contrat signé, une souscription en
// cours, un contrat de test et leurs lectures de documents : rien n'est perdu.
@Testcontainers
class PlusieursContratsMigrationIT {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final List<String> TABLES = List.of("souscription.souscription", "gestion.contrat_gestion",
			"decouverte.consultation_document");

	@Test
	@DisplayName("V84 : aucune ligne perdue ; lectures servies pour un contrat signé ou de test, gardées pour une souscription en cours")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		Flyway.configure().dataSource(base).target("83").load().migrate();
		UUID signee = UUID.randomUUID();
		UUID enCours = UUID.randomUUID();
		UUID contratDeTest = UUID.randomUUID();
		UUID lectrice = UUID.randomUUID();
		for (UUID cliente : List.of(signee, enCours, contratDeTest, lectrice)) {
			sql.update("insert into decouverte.consultation_document (customer_id, produit, document, version_document, "
					+ "ouvert_le, coche_le) values (?, 'PER', 'DIC', 'V1', now(), now())", cliente);
		}
		sql.update("insert into souscription.souscription (customer_id, produit, statut, montant, origine_fonds, "
				+ "numero_contrat, cree_le, signee_le) values (?, 'PER', 'SIGNEE', 500, 'REVENUS', 'PER-A', now(), now())",
				signee);
		sql.update("insert into souscription.souscription (customer_id, produit, statut, montant, origine_fonds, "
				+ "codes_faux, cree_le) values (?, 'PER', 'EN_COURS', 300, 'EPARGNE', 2, now())", enCours);
		contrat(sql, "PER-A", signee);
		contrat(sql, "PER-T", contratDeTest);
		List<String> avant = lignes(sql, "");

		Flyway.configure().dataSource(base).target("84").load().migrate();

		assertThat(lignes(sql, " - 'abandonnee_le' - 'souscription_id' - 'servie_le'")).isEqualTo(avant);
		assertThat(sql.queryForList("select customer_id from decouverte.consultation_document where servie_le is null",
				UUID.class)).containsExactlyInAnyOrder(enCours, lectrice);
		assertThat(sql.queryForObject("select s.customer_id from decouverte.consultation_document d "
				+ "join souscription.souscription s on s.id = d.souscription_id where d.customer_id = ?", UUID.class, enCours))
				.isEqualTo(enCours);

		// Un second contrat et une nouvelle souscription sont possibles ; jamais deux souscriptions en cours.
		contrat(sql, "PER-B", signee);
		commencer(sql, signee);
		assertThatThrownBy(() -> commencer(sql, enCours)).isInstanceOf(DuplicateKeyException.class);
	}

	private static void commencer(JdbcTemplate sql, UUID cliente) {
		sql.update("insert into souscription.souscription (customer_id, produit, statut, montant, origine_fonds, cree_le) "
				+ "values (?, 'PER', 'EN_COURS', 100, 'REVENUS', now())", cliente);
	}

	private static void contrat(JdbcTemplate sql, String numero, UUID cliente) {
		sql.update("insert into gestion.contrat_gestion (numero_contrat, customer_id, produit, mode, profil, cree_le, "
				+ "change_le) values (?, ?, 'PER', 'PILOTEE', 'EQUILIBRE', now(), now())", numero, cliente);
	}

	/** Contenu de chaque table, sans les colonnes ajoutées par V84. */
	private static List<String> lignes(JdbcTemplate sql, String sansColonnes) {
		return TABLES.stream().flatMap(t -> sql.queryForList("select (to_jsonb(t)" + sansColonnes + ")::text from " + t
				+ " t order by 1", String.class).stream()).toList();
	}

}
