package com.example.compteunique.credit;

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

// CU-606 : la migration V82 ajoute aux plans déjà validés le coût de l'assurance de la banque, sans rien changer d'autre.
@Testcontainers
class AssurancesMigrationIT {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Test
	@DisplayName("V82 : 50 € par mois pour 200 000 € à 0,30 % ; montants et date de validation identiques")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		Flyway.configure().dataSource(base).target("81").load().migrate();
		sql.update("insert into credit.dossier_immobilier (customer_id, statut, etape, version, cree_le, modifie_le, efface_le) "
				+ "values ('00000000-0000-4000-8000-00000000000a'::uuid, 'EN_PREPARATION', 'RECAPITULATIF', 8, now(), now(), '2027-06-25')");
		sql.update("""
				insert into credit.plan_financement (dossier_id, nature_bien, usage_bien, prix, travaux, frais_agence, frais_notaire,
				 apport, montant, duree_ans, decalage_mois, jour_prelevement, mensualite, cout_total, taeg_pct, taux_nominal_pct,
				 taux_assurance_pct, garantie_pct, frais_dossier, frais_garantie, taux_usure_pct, valide_le)
				select id, 'NEUF', 'RESIDENCE_PRINCIPALE', 250000, 0, 5000, 18780, 73780, 200000, 20, 0, 5, 1240.99, 101497.60, 4.58,
				 3.80, 0.30, 1.33, 1000, 2660, 5.40, now() from credit.dossier_immobilier""");
		List<Map<String, Object>> avant = sql.queryForList("select * from credit.plan_financement");

		Flyway.configure().dataSource(base).load().migrate();

		Map<String, Object> apres = sql.queryForMap("select * from credit.plan_financement");
		assertThat((BigDecimal) apres.remove("assurance_mensuelle")).isEqualByComparingTo("50");
		assertThat(apres).isEqualTo(avant.get(0));
	}

}
