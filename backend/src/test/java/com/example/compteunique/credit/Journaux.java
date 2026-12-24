package com.example.compteunique.credit;

import org.springframework.boot.test.system.CapturedOutput;

/** Journaux à contrôler sans l'heure des lignes : « 23:29:55.932545001 » contient par hasard le montant « 4500 ». */
final class Journaux {

	private Journaux() {
	}

	static String sansHeure(CapturedOutput journaux) {
		return journaux.getAll().replaceAll("\"time\":\"[^\"]*\"", "");
	}

}
