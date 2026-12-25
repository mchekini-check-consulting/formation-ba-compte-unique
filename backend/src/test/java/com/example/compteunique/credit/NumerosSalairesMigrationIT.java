package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// CU-604 : la migration V79 donne un numéro à chaque salaire déjà déclaré, sans rien changer d'autre.
@Testcontainers
class NumerosSalairesMigrationIT {

	private static final String SALAIRES = "select customer_id, position, montant, contrat, debut from credit.salaire_declare order by 1, 2";
	private static final String SITUATIONS = "select * from credit.situation_declaree order by customer_id";
	private static final String CONFIRMATIONS = "select id, version, confirme_le, confirme_version, confirme_situation from credit.dossier_immobilier";

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Test
	@DisplayName("V79 : un numéro différent par salaire ; montants, versions et confirmations identiques")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		Flyway.configure().dataSource(base).target("78").load().migrate();
		for (String cliente : List.of("00000000-0000-4000-8000-00000000000a", "00000000-0000-4000-8000-00000000000b")) {
			sql.update("insert into credit.situation_declaree (customer_id, version, efface_le) values (?::uuid, 5, '2027-12-24')", cliente);
			for (int position = 0; position < 2; position++) {
				sql.update("insert into credit.salaire_declare values (?::uuid, ?, 4500.12, 'CDI', '2019-09-02')", cliente, position);
			}
			sql.update("insert into credit.dossier_immobilier (customer_id, statut, etape, version, cree_le, modifie_le, efface_le, "
					+ "confirme_le, confirme_version, confirme_situation) values (?::uuid, 'EN_PREPARATION', 'RECAPITULATIF', 8, now(), now(), "
					+ "'2027-06-24', now(), 8, 5)", cliente);
		}
		List<Map<String, Object>> salaires = sql.queryForList(SALAIRES);
		List<Map<String, Object>> situations = sql.queryForList(SITUATIONS);
		List<Map<String, Object>> confirmations = sql.queryForList(CONFIRMATIONS);

		Flyway.configure().dataSource(base).load().migrate();

		assertThat(sql.queryForList("select numero from credit.salaire_declare", Long.class)).hasSize(4).doesNotContainNull()
				.doesNotHaveDuplicates();
		assertThat(sql.queryForList(SALAIRES)).isEqualTo(salaires);
		assertThat(sql.queryForList(SITUATIONS)).isEqualTo(situations);
		assertThat(sql.queryForList(CONFIRMATIONS)).isEqualTo(confirmations);
	}

}
