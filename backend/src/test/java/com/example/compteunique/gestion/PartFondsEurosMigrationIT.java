package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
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

// CU-544 (GP-01) contre un vrai PostgreSQL : la migration V54 donne 75 / 50 / 25 % de fonds en euros à toute la grille
// PER et aux quotas de l'assurance vie (valeurs par défaut comprises), sans rien changer d'autre en base : les contrats
// déjà en gestion pilotée et leurs placements ne sont pas modifiés (scénarios 6 et 7).
@Testcontainers
class PartFondsEurosMigrationIT {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	/** Les deux seules tables que la migration modifie. */
	private static final List<String> PARAMETRES = List.of("gestion.grille_horizon_per", "gestion.quota_non_cote_av");

	@Test
	@DisplayName("V54 : paramètres à 75 / 50 / 25 %, aucune autre donnée modifiée (contrat piloté existant inchangé)")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		Flyway.configure().dataSource(base).target("53").load().migrate();
		sql.update("insert into gestion.contrat_gestion (numero_contrat, customer_id, produit, mode, profil, cree_le, "
				+ "change_le) values ('AV-IT000544', gen_random_uuid(), 'AV', 'PILOTEE', 'EQUILIBRE', now(), now())");
		sql.update("insert into gestion.reequilibrage (numero_contrat, demande_le, montant_arbitre) "
				+ "values ('AV-IT000544', now(), 150.32)");
		Map<String, String> avant = empreintes(sql);

		// V54 seulement : les migrations suivantes (ex. V55 de CU-545, barème de l'impôt) ont leur propre test.
		Flyway.configure().dataSource(base).target("54").load().migrate();

		assertThat(empreintes(sql)).isEqualTo(avant);
		List<Map<String, Object>> grille = sql.queryForList("select profil, part_fonds_euros_pct, defaut_fonds_euros_pct, "
				+ "part_min_faible_risque_pct, part_min_non_cote_pct from gestion.grille_horizon_per");
		assertThat(grille).hasSize(12).allSatisfy(l -> {
			String attendu = attendu((String) l.get("profil"));
			assertThat(l.get("part_fonds_euros_pct")).hasToString(attendu);
			assertThat(l.get("defaut_fonds_euros_pct")).hasToString(attendu);
		});
		// Faible risque et non coté inchangés (V36) : Prudent à 0 an toujours à 90 %, Dynamique à 10 ans à 8 % de non coté.
		assertThat(sql.queryForObject("select part_min_faible_risque_pct from gestion.grille_horizon_per "
				+ "where profil = 'PRUDENT' and annees_min = 0", String.class)).isEqualTo("90.00");
		assertThat(sql.queryForObject("select part_min_non_cote_pct from gestion.grille_horizon_per "
				+ "where profil = 'DYNAMIQUE' and annees_min = 10", String.class)).isEqualTo("8.00");
		assertThat(sql.queryForList("select profil, part_fonds_euros_pct, defaut_fonds_euros_pct, part_min_non_cote_pct "
				+ "from gestion.quota_non_cote_av order by part_min_non_cote_pct")).satisfiesExactly(
						q -> assertThat(q).containsEntry("profil", "PRUDENT").extractingByKey("part_fonds_euros_pct")
								.hasToString("75.00"),
						q -> assertThat(q).containsEntry("profil", "EQUILIBRE").extractingByKey("part_fonds_euros_pct")
								.hasToString("50.00"),
						q -> assertThat(q).containsEntry("profil", "DYNAMIQUE").extractingByKey("defaut_fonds_euros_pct")
								.hasToString("25.00"));
		assertThat(sql.queryForObject("select mode || ' ' || profil from gestion.contrat_gestion "
				+ "where numero_contrat = 'AV-IT000544'", String.class)).isEqualTo("PILOTEE EQUILIBRE");
	}

	private static String attendu(String profil) {
		return switch (profil) {
			case "PRUDENT" -> "75.00";
			case "EQUILIBRE" -> "50.00";
			default -> "25.00";
		};
	}

	/** Empreinte du contenu de chaque table de l'application, hors historique Flyway et paramètres modifiés. */
	private static Map<String, String> empreintes(JdbcTemplate sql) {
		Map<String, String> empreintes = new LinkedHashMap<>();
		for (String table : sql.queryForList("select table_schema || '.' || table_name from information_schema.tables "
				+ "where table_type = 'BASE TABLE' and table_schema not in ('pg_catalog', 'information_schema') "
				+ "and table_name <> 'flyway_schema_history' order by 1", String.class)) {
			if (!PARAMETRES.contains(table)) {
				empreintes.put(table, sql.queryForObject(
						"select coalesce(md5(string_agg(t::text, '|' order by t::text)), '') from " + table + " t",
						String.class));
			}
		}
		return empreintes;
	}

}
