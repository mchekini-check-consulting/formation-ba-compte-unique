package com.example.compteunique.credit;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// CU-604 : antivirus simulé, en local, dev et qualif seulement (documents fictifs) : il ne contrôle rien.
@Component
@ConditionalOnProperty(name = { "app.fonctionnalites.outils-test", "app.documents.antivirus-simule" }, havingValue = "true")
class AntivirusSimule implements Antivirus {

	@Override
	public Resultat controler(UUID cliente, byte[] contenu) {
		return Resultat.AUCUN_VIRUS;
	}

}
