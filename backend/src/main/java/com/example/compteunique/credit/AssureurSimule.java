package com.example.compteunique.credit;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// CU-619 : assureur simulé, en local, dev et qualif seulement : il ne pose aucune question et répond la réponse choisie sur
// /test/scenarios, une fois.
@Component
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
class AssureurSimule implements Assureur {

	private final OutilsAssurance outils;

	AssureurSimule(OutilsAssurance outils) {
		this.outils = outils;
	}

	@Override
	public Reponse demander(UUID cliente, long numero) {
		return outils.consommer(cliente, numero);
	}

}
