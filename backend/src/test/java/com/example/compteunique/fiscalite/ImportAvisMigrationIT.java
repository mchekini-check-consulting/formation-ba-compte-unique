package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// CU-545 (PER-26) contre un vrai PostgreSQL : la migration V55 garde les situations fiscales existantes (origine
// « saisie », sans méthode), n'accepte une méthode de lecture que pour un avis d'imposition, et initialise le barème de
// l'impôt des revenus 2023, 2024 et 2025 du ticket. Aucune colonne pour le revenu, le nombre de parts ou l'identité.
@Testcontainers
class ImportAvisMigrationIT {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Test
	@DisplayName("V55 : situations existantes inchangées, origine et méthode contrôlées, barème 2023-2025 initialisé")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		Flyway.configure().dataSource(base).target("54").load().migrate();
		sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, annee_plafond, tmi, saisie_le) "
				+ "values (gen_random_uuid(), 5000, 2026, 30, now())");

		Flyway.configure().dataSource(base).load().migrate();

		assertThat(sql.queryForMap("select plafond_euros, annee_plafond, tmi, origine, methode_lecture "
				+ "from fiscalite.situation_fiscale")).containsEntry("origine", "SAISIE").containsEntry("methode_lecture", null)
				.containsEntry("annee_plafond", 2026);
		sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, annee_plafond, tmi, saisie_le, "
				+ "origine, methode_lecture) values (gen_random_uuid(), 4710, 2026, 30, now(), 'AVIS_IMPOSITION', 'OCR')");
		assertThatThrownBy(() -> sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, "
				+ "annee_plafond, tmi, saisie_le, origine) values (gen_random_uuid(), 1, 2026, 30, now(), 'AVIS_IMPOSITION')"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> sql.update("insert into fiscalite.situation_fiscale (customer_id, plafond_euros, "
				+ "annee_plafond, tmi, saisie_le, methode_lecture) values (gen_random_uuid(), 1, 2026, 30, now(), 'OCR')"))
				.isInstanceOf(DataIntegrityViolationException.class);

		List<String> colonnes = sql.queryForList("select column_name from information_schema.columns "
				+ "where table_schema = 'fiscalite' and table_name = 'situation_fiscale'", String.class);
		assertThat(colonnes).noneMatch(c -> c.contains("revenu") || c.contains("parts") || c.contains("fiscal")
				|| c.contains("nom") || c.contains("reference"));

		List<Map<String, Object>> bareme = sql.queryForList("select annee_revenus, debut_euros, taux "
				+ "from fiscalite.bareme_impot order by annee_revenus, debut_euros");
		assertThat(bareme).hasSize(15);
		assertThat(sql.queryForList("select debut_euros from fiscalite.bareme_impot where annee_revenus = 2025 "
				+ "order by debut_euros", Integer.class)).containsExactly(0, 11601, 29580, 84578, 181918);
		assertThat(sql.queryForList("select debut_euros from fiscalite.bareme_impot where annee_revenus = 2024 "
				+ "order by debut_euros", Integer.class)).containsExactly(0, 11498, 29316, 83824, 180295);
		assertThat(sql.queryForList("select debut_euros from fiscalite.bareme_impot where annee_revenus = 2023 "
				+ "order by debut_euros", Integer.class)).containsExactly(0, 11295, 28798, 82342, 177107);
		assertThat(sql.queryForList("select taux from fiscalite.bareme_impot where annee_revenus = 2025 "
				+ "order by debut_euros", Integer.class)).containsExactly(0, 11, 30, 41, 45);
	}

}
