package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// CU-707 contre un vrai PostgreSQL : V86 sur une base qui contient déjà des virements de tous les statuts.
@Testcontainers
class GrosVirementsMigrationIT {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Test
	@DisplayName("V86 : aucun virement perdu ni modifié ; les anciens ne sont ni fictifs ni liés à une demande")
	void migration() {
		DriverManagerDataSource base = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		JdbcTemplate sql = new JdbcTemplate(base);
		String[] dossiers = { "classpath:db/migration", "classpath:db/demo" };
		Flyway.configure().dataSource(base).locations(dossiers).target("85").load().migrate();
		sql.update("""
				insert into beneficiaire (customer_id, iban, nom_verifie, resultat_verification, libelle, ajoute_le, statut)
				select customer_id, 'DE89370400440532013000', 'Garage', 'CORRESPOND', 'Garage', now(), 'ACTIF' from compte
				order by id limit 1""");
		for (String statut : List.of("EN_ATTENTE_SIGNATURE", "EXECUTE", "REFUSE", "ANNULE")) {
			sql.update("""
					insert into virement (compte_id, beneficiaire_id, nom_beneficiaire, iban_beneficiaire, montant_centimes,
					 libelle, statut, cree_le, execute_le, code_hache, code_envoye_le)
					select c.id, b.id, 'Garage', b.iban, 1200000, 'x', ?, now(), now(), 'x', now()
					from beneficiaire b join compte c on c.customer_id = b.customer_id order by c.id limit 1""", statut);
		}
		String lignes = "select (to_jsonb(v) - 'demande_id' - 'fictif')::text from virement v order by id";
		List<String> avant = sql.queryForList(lignes, String.class);
		assertThat(avant).hasSizeGreaterThanOrEqualTo(4);

		Flyway.configure().dataSource(base).locations(dossiers).target("86").load().migrate();

		assertThat(sql.queryForList(lignes, String.class)).isEqualTo(avant);
		assertThat(sql.queryForObject("select count(*) from virement where fictif or demande_id is not null", Integer.class))
				.isZero();
	}

}
