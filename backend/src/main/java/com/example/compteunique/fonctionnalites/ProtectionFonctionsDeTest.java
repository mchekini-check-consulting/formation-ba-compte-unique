package com.example.compteunique.fonctionnalites;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Décision PO du 30/11/2026 : toute fonction de test refuse de s'exécuter en preprod et en prod, même si sa variable y
 * est activée par erreur. L'environnement est lu dans KAFKA_GROUP_ID_PREFIXE (cu-epargne-&lt;environnement&gt;), sans
 * laquelle l'application ne démarre pas. Seuls local, dev, qualif et les tests automatiques sont autorisés : un
 * environnement inconnu est traité comme la prod. Les interrupteurs sont alors forcés à « false » avant tout.
 */
public class ProtectionFonctionsDeTest implements EnvironmentPostProcessor {

	static final String VARIABLE = "KAFKA_GROUP_ID_PREFIXE";

	/** Interrupteurs de toutes les fonctions de test (application.yaml). */
	static final List<String> INTERRUPTEURS = List.of("app.test.journal-consultable", "app.test.virements-simules",
			"app.test.livret-a-simule", "app.test.date-metier-modifiable", "app.test.taux-usure-modifiable",
			"app.test.catalogue-simule",
			"app.test.evenements-simules", "app.test.ordres-simules", "app.test.execution-simulee",
			"app.test.registre-simule", "app.test.pannes-simulees", "app.messages.capture",
			"app.fonctionnalites.outils-test", "app.fonctionnalites.gros-virements");

	private static final Pattern AUTORISES = Pattern.compile("(^|-)(local|dev|qualif|test)$");

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environnement, SpringApplication application) {
		String prefixe = environnement.getProperty(VARIABLE, "").strip();
		if (!AUTORISES.matcher(prefixe).find()) {
			Map<String, Object> desactives = INTERRUPTEURS.stream()
					.collect(Collectors.toMap(Function.identity(), interrupteur -> "false"));
			environnement.getPropertySources().addFirst(new MapPropertySource("protection-fonctions-de-test", desactives));
		}
	}

}
