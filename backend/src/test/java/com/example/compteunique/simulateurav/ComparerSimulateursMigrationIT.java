package com.example.compteunique.simulateurav;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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

// CU-708 : V85 sur une base déjà remplie ; une version ajoutée par table, les anciennes gardées.
@Testcontainers
class ComparerSimulateursMigrationIT {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Test
	@DisplayName("V85 : une ligne de plus par table, copiée de la version en vigueur, maximums à 5 % ; anciennes inchangées")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		Flyway.configure().dataSource(base).target("84").load().migrate();
		// Une version ajoutée le jour même par /test/parametres : la nouvelle commence le lendemain.
		sql.update("""
				insert into simulateur.parametre_simulateur_av (debut_validite, rendement_uc_prudent_pct,
				 rendement_uc_equilibre_pct, rendement_uc_dynamique_pct, rendement_uc_libre_pct,
				 frais_fonds_euros_defaut_pct, versement_initial_min, versement_max, duree_min_ans, duree_max_ans,
				 rendement_max_pct, frais_max_pct)
				values ((now() at time zone 'Europe/Paris')::date, 2, 4, 5, 4, 0.65, 100, 10000000, 1, 30, 8, 3)""");
		List<String> av = lignes(sql, "av");
		List<String> per = lignes(sql, "per");

		Flyway.configure().dataSource(base).target("85").load().migrate();

		assertThat(lignes(sql, "av")).hasSize(3).containsAll(av);
		assertThat(lignes(sql, "per")).hasSize(2).containsAll(per);
		for (String table : List.of("av", "per")) {
			Map<String, Object> derniere = sql.queryForMap("select *, debut_validite - (now() at time zone "
					+ "'Europe/Paris')::date as jours from simulateur.parametre_simulateur_" + table
					+ " order by debut_validite desc limit 1");
			assertThat((BigDecimal) derniere.get("frais_max_pct")).isEqualByComparingTo("5");
			assertThat((BigDecimal) derniere.get("frais_versement_max_pct")).isEqualByComparingTo("5");
			assertThat((BigDecimal) derniere.get("rendement_max_pct")).isEqualByComparingTo("8");
			assertThat(derniere).containsEntry("valide_conformite", false).containsEntry("jours",
					"av".equals(table) ? 1 : 0);
			assertThat((BigDecimal) derniere.get("rendement_uc_prudent_pct")).as("version en vigueur copiée")
					.isEqualByComparingTo("av".equals(table) ? "2" : "3");
		}
	}

	private static List<String> lignes(JdbcTemplate sql, String table) {
		return sql.queryForList("select (to_jsonb(t) - 'frais_versement_max_pct')::text from "
				+ "simulateur.parametre_simulateur_" + table + " t order by debut_validite", String.class);
	}

}
