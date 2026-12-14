package com.example.compteunique.fonctionnalites;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.boot.EnvironmentPostProcessor;
import org.yaml.snakeyaml.Yaml;

// Décision PO du 30/11/2026 : fonctions de test refusées en preprod et prod, même variable activée par erreur.
class ProtectionFonctionsDeTestTest {

	private static MockEnvironment environnement(String prefixe) {
		MockEnvironment env = new MockEnvironment();
		ProtectionFonctionsDeTest.INTERRUPTEURS.forEach(i -> env.setProperty(i, "true"));
		if (prefixe != null) {
			env.setProperty(ProtectionFonctionsDeTest.VARIABLE, prefixe);
		}
		new ProtectionFonctionsDeTest().postProcessEnvironment(env, null);
		return env;
	}

	@Test
	@DisplayName("Preprod, prod, environnement inconnu ou absent : tous les interrupteurs de test forcés à « false »")
	void refuseesEnPreprodEtProd() {
		for (String prefixe : new String[] { "cu-epargne-preprod", "cu-epargne-prod", "cu-epargne-autre", "", null }) {
			MockEnvironment env = environnement(prefixe);
			assertThat(ProtectionFonctionsDeTest.INTERRUPTEURS).as("prefixe " + prefixe)
					.allSatisfy(i -> assertThat(env.getProperty(i)).isEqualTo("false"));
		}
	}

	@Test
	@DisplayName("Local, dev, qualif et tests automatiques : les interrupteurs gardent leur valeur")
	void autoriseesAilleurs() {
		for (String prefixe : List.of("cu-epargne-local", "cu-epargne-dev", "cu-epargne-qualif", "test")) {
			MockEnvironment env = environnement(prefixe);
			assertThat(ProtectionFonctionsDeTest.INTERRUPTEURS)
					.allSatisfy(i -> assertThat(env.getProperty(i)).isEqualTo("true"));
		}
	}

	@Test
	@DisplayName("La protection est chargée au démarrage et couvre tous les interrupteurs app.test.* d'application.yaml")
	@SuppressWarnings("unchecked")
	void couvreTout() throws IOException {
		Map<String, Object> yaml = new Yaml().load(Files.readString(Path.of("src/main/resources/application.yaml")));
		Map<String, Object> test = (Map<String, Object>) ((Map<String, Object>) yaml.get("app")).get("test");
		assertThat(ProtectionFonctionsDeTest.INTERRUPTEURS)
				.containsAll(test.keySet().stream().map(cle -> "app.test." + cle).toList());
		assertThat(Files.readString(Path.of("src/main/resources/META-INF/spring.factories")))
				.contains(EnvironmentPostProcessor.class.getName() + "=" + ProtectionFonctionsDeTest.class.getName());
		assertThat(SpringFactoriesLoader.forDefaultResourceLocation().load(EnvironmentPostProcessor.class,
				SpringFactoriesLoader.ArgumentResolver.none(), (type, nom, echec) -> { }))
				.anyMatch(p -> p instanceof ProtectionFonctionsDeTest);
	}

	@Test
	@DisplayName("helm.yaml : pages de test désactivées en preprod et prod ; 6 décimales des parts dans tous les "
			+ "environnements")
	@SuppressWarnings("unchecked")
	void helm() throws IOException {
		Map<String, Object> helm = new Yaml().load(Files.readString(Path.of("..", "helm.yaml")));
		Map<String, Object> variables = ((List<Map<String, Object>>) helm.get("applications")).stream()
				.filter(a -> "backend".equals(a.get("name"))).findFirst()
				.map(a -> ((List<Map<String, Object>>) a.get("envList")).stream()
						.collect(Collectors.toMap(v -> (String) v.get("key"), v -> v.get("value"))))
				.orElseThrow();
		assertThat(variables.get("PARTS_DECIMALES")).isEqualTo("6");
		for (String cle : List.of("EXECUTION_SIMULEE", "REGISTRE_SIMULE", "ORDRES_SIMULES", "TAUX_USURE_MODIFIABLE")) {
			if (variables.containsKey(cle)) {
				assertThat((Map<String, Object>) variables.get(cle)).as(cle).containsEntry("preprod", "false")
						.containsEntry("prod", "false");
			}
		}
	}

}
