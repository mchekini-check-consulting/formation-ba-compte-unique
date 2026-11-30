package com.example.compteunique.recette;

/** CU-494 : résultat simulé du prochain contrôle gel des avoirs / PPE ; le code est celui du bouchon (CU-6). */
public enum ResultatControleTest {

	NORMAL("CONFORME"), PPE("PEP"), GEL("SANCTIONNE"), SANS_REPONSE("INDISPONIBLE");

	private final String casDuBouchon;

	ResultatControleTest(String casDuBouchon) {
		this.casDuBouchon = casDuBouchon;
	}

	public String casDuBouchon() {
		return casDuBouchon;
	}

}
