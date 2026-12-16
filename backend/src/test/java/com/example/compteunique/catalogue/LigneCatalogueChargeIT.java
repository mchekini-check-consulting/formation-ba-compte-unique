package com.example.compteunique.catalogue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.datemetier.DateMetier;

// TECH-18 (décision PO du 16/12/2026) : avec LOG_LEVEL=warn (niveau de la production, helm.yaml), la ligne « catalogue
// chargé » du batch catalogue sort quand même, au niveau info, avec ses champs (layer, date) : la règle Grafana de 3 h
// fonctionne en production. Les autres lignes info de l'application restent masquées.
@SpringBootTest(properties = { "LOG_LEVEL=WARN", "app.test.date-metier-modifiable=true",
		"app.catalogue.verification-ms=1000000000", "app.catalogue.rattrapage-jours=1" })
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class LigneCatalogueChargeIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ChargementCatalogue chargement;

	@Autowired
	private DateMetier dateMetier;

	@Test
	@DisplayName("Niveau général warn : « catalogue chargé » sort au niveau info, une seule fois ; les autres lignes info "
			+ "(« catalogue rattrapé », début et fin des services) non")
	void catalogueChargeToujoursVisible(CapturedOutput sortie) {
		dateMetier.changer(LocalDateTime.of(2027, 3, 2, 2, 0), "Test TECH-18");
		chargement.deposer("catalogue_uc_2027-03-01.csv",
				FichiersCatalogue.principal().replace("2026-11-20", "2027-03-01"));
		chargement.deposer("catalogue_uc_2027-03-02.csv",
				FichiersCatalogue.principal().replace("2026-11-20", "2027-03-02"));

		chargement.lancer(Declenchement.AUTOMATIQUE);
		dateMetier.revenirALaDateReelle("Test TECH-18");

		List<String> lignes = sortie.getOut().lines().toList();
		assertThat(lignes).filteredOn(l -> l.contains("\"msg\":\"catalogue chargé\"")).singleElement()
				.satisfies(l -> assertThat(l).contains("\"level\":\"INFO\"", "\"layer\":\"service\"",
						"\"method\":\"ChargementCatalogue.lancer\"", "\"date\":\"2027-03-02\""));
		assertThat(lignes).noneMatch(l -> l.contains("\"msg\":\"catalogue rattrapé\""))
				.noneMatch(l -> l.contains("call completed"))
				.noneMatch(l -> l.contains("\"msg\":\"catalogue chargé\"") && l.contains("RATTRAPAGE"));
	}

}
