package com.example.compteunique.fonctionnalites;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Lot 3 (PO, 27/11/2026), test des liens côté configuration : un bouton « Bientôt » ne doit jamais correspondre à un
// interrupteur activé. Seules les fonctionnalités livrées (page développée) peuvent être à "true" dans helm.yaml :
// livrer une fonctionnalité, c'est ajouter sa page, la déclarer ici et passer son interrupteur à "true".
class InterrupteursHelmTest {

	/** Fonctionnalités livrées : leur interrupteur peut être activé. */
	private static final Set<String> LIVREES = Set.of("FONCTIONNALITE_OUTILS_TEST",
			// AV-09 (CU-334) / PER-10 (CU-317) : page /suivi (PO, 02/12/2026).
			"FONCTIONNALITE_SUIVI_CONTRAT",
			// AV-03 (CU-332) / PER-05 (CU-350) : page /versement-libre (PO, 02/12/2026, V14).
			"FONCTIONNALITE_VERSEMENT_LIBRE",
			// GL-01 (CU-525) : répartition des versements libres en gestion libre, dans la page /versement-libre (PO,
			// 03/12/2026, point 8). Le panneau « Ma répartition » du tunnel de souscription reste « Bientôt » (SOU-02).
			"FONCTIONNALITE_REPARTITION_GESTION_LIBRE",
			// PER-08 (CU-315) : part déductible des versements PER et page « Ma situation fiscale » (PO, 04/12/2026).
			"FONCTIONNALITE_SITUATION_FISCALE",
			// CU-355 : page /simulateur-credit, rubrique Simulateurs (BA, 14/12/2026), activée en dev et qualif.
			"FONCTIONNALITE_SIMULATEUR_CREDIT",
			// CU-589 : page /simulateur-credit-immobilier (PO, 23/12/2026), activée en dev et qualif.
			"FONCTIONNALITE_SIMULATEUR_CREDIT_IMMO",
			// CU-548 / CU-549 : simulateur d'assurance vie (BA, 17/12/2026), activé en dev et qualif.
			"FONCTIONNALITE_SIMULATEUR_AV",
			// CU-555 à CU-557 : simulateur PER (BA, 17/12/2026), activé en dev et qualif.
			"FONCTIONNALITE_SIMULATEUR_PER",
			// CU-354 : page /patrimoine (vue 360, lot V1, BA 18/12/2026), activée en dev et qualif.
			"FONCTIONNALITE_PATRIMOINE",
			// AV-08 (CU-339) / PER-12 (CU-319) : page /arbitrage (BA, 21/12/2026), activée en dev seulement.
			"FONCTIONNALITE_ARBITRAGE",
			// AV-11 (CU-340) : page /rachat (PO, 22/12/2026), activée en dev seulement.
			"FONCTIONNALITE_RACHAT",
			// AV-14 (CU-343) / PER-33 (CU-620) : page /beneficiaires-deces (PO, 23/12/2026), activée en dev seulement.
			"FONCTIONNALITE_BENEFICIAIRES_DECES",
			// CU-600 : page /dossier-pret-immobilier (PO, 24/12/2026), activée en dev seulement.
			"FONCTIONNALITE_DEMANDE_CREDIT_IMMO",
				// CU-707 : gros virements, page /virement (PO, 26/12/2026), activé en dev et qualif.
				"FONCTIONNALITE_GROS_VIREMENTS");

	private static final Pattern INTERRUPTEUR = Pattern
			.compile("- key: (FONCTIONNALITE_[A-Z_]+)\\s*\\n\\s*value: ([^\\n]+)");

	private static Map<String, String> interrupteurs() throws IOException {
		String helm = Files.readString(Path.of("..", "helm.yaml"));
		Map<String, String> valeurs = new LinkedHashMap<>();
		Matcher m = INTERRUPTEUR.matcher(helm.replace("\r\n", "\n"));
		while (m.find()) {
			valeurs.put(m.group(1), m.group(2));
		}
		return valeurs;
	}

	@Test
	@DisplayName("helm.yaml : 32 interrupteurs ; seuls ceux des fonctionnalités livrées peuvent être activés")
	void aucunBoutonBientotActive() throws IOException {
		Map<String, String> valeurs = interrupteurs();

		assertThat(valeurs).hasSize(32);
		valeurs.forEach((cle, valeur) -> {
			if (!LIVREES.contains(cle)) {
				assertThat(valeur).as(cle + " : fonctionnalité sans page, interrupteur à laisser à \"false\"")
						.doesNotContain("true");
			}
		});
	}

	@Test
	@DisplayName("AV-08 / PER-12 : arbitrage activé en dev seulement (en qualif, l'exécution des ordres est suspendue)")
	void arbitrageEnDevSeulement() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_ARBITRAGE"))
				.isEqualTo("{dev: \"true\", qualif: \"false\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("AV-11 : rachat partiel activé en dev seulement ; clôture (CU-341) désactivée partout")
	void rachatEnDevSeulement() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_RACHAT"))
				.isEqualTo("{dev: \"true\", qualif: \"false\", preprod: \"false\", prod: \"false\"}");
		assertThat(interrupteurs().get("FONCTIONNALITE_CLOTURE_ASSURANCE_VIE")).isEqualTo("\"false\"");
	}

	@Test
	@DisplayName("CU-343 / CU-620 : bénéficiaires en cas de décès activés en dev seulement")
	void beneficiairesDecesEnDevSeulement() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_BENEFICIAIRES_DECES"))
				.isEqualTo("{dev: \"true\", qualif: \"false\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-600 : dossier de prêt immobilier activé en dev seulement ; désactivé par défaut dans l'application")
	void dossierImmobilierEnDevSeulement() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_DEMANDE_CREDIT_IMMO"))
				.isEqualTo("{dev: \"true\", qualif: \"false\", preprod: \"false\", prod: \"false\"}");
		assertThat(Files.readString(Path.of("src", "main", "resources", "application.yaml")))
				.contains("demande-credit-immo: ${FONCTIONNALITE_DEMANDE_CREDIT_IMMO:false}");
	}

	@Test
	@DisplayName("CU-707 : gros virements activés en dev et qualif, désactivés en preprod et prod et par défaut dans l'application")
	void grosVirementsHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_GROS_VIREMENTS"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
		assertThat(Files.readString(Path.of("src", "main", "resources", "application.yaml")))
				.contains("gros-virements: ${FONCTIONNALITE_GROS_VIREMENTS:false}");
	}

	@Test
	@DisplayName("D4 : « Outils de test » activé en dev et qualif seulement")
	void outilsDeTestHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_OUTILS_TEST"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("V14 (PO 02/12/2026) : versement libre activé en dev et qualif, désactivé en preprod et prod")
	void versementLibreHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_VERSEMENT_LIBRE"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-355 : simulateur de crédit activé en dev et qualif, désactivé en preprod et prod")
	void simulateurCreditHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_SIMULATEUR_CREDIT"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-589 : simulateur de prêt immobilier activé en dev et qualif, désactivé en preprod et prod")
	void simulateurCreditImmoHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_SIMULATEUR_CREDIT_IMMO"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-548 : simulateur d'assurance vie activé en dev et qualif, désactivé en preprod et prod")
	void simulateurAvHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_SIMULATEUR_AV"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-555 : simulateur PER activé en dev et qualif, désactivé en preprod et prod")
	void simulateurPerHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_SIMULATEUR_PER"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("GL-01 (PO 03/12/2026, point 8) : répartition en gestion libre activée en dev et qualif seulement")
	void repartitionGestionLibreHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_REPARTITION_GESTION_LIBRE"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("PER-08 (CU-315) : situation fiscale activée en dev et qualif seulement")
	void situationFiscaleHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_SITUATION_FISCALE"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-354 : Mon patrimoine activé en dev et qualif, désactivé en preprod et prod")
	void patrimoineHorsPreprodEtProd() throws IOException {
		assertThat(interrupteurs().get("FONCTIONNALITE_PATRIMOINE"))
				.isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

	@Test
	@DisplayName("CU-543 (PO 09/12/2026) : panne simulée du versement libre en dev et qualif, jamais en preprod ni en prod")
	void pannesSimuleesHorsPreprodEtProd() throws IOException {
		String helm = Files.readString(Path.of("..", "helm.yaml")).replace("\r\n", "\n");
		Matcher m = Pattern.compile("- key: PANNES_SIMULEES\\s*\\n\\s*value: ([^\\n]+)").matcher(helm);

		assertThat(m.find()).isTrue();
		assertThat(m.group(1)).isEqualTo("{dev: \"true\", qualif: \"true\", preprod: \"false\", prod: \"false\"}");
	}

}
