package com.example.compteunique.credit;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// CU-604 : antivirus simulé, en local, dev et qualif seulement (documents fictifs) : il ne contrôle rien. CU-619 : il répond le
// résultat choisi sur /test/scenarios, une fois.
@Component
@ConditionalOnProperty(name = { "app.fonctionnalites.outils-test", "app.documents.antivirus-simule" }, havingValue = "true")
class AntivirusSimule implements Antivirus {

	private final ScenariosAntivirus scenarios;

	AntivirusSimule(ScenariosAntivirus scenarios) {
		this.scenarios = scenarios;
	}

	@Override
	public Resultat controler(UUID cliente, byte[] contenu) {
		return scenarios.consommer(cliente);
	}

}
