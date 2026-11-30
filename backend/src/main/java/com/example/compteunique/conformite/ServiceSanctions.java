package com.example.compteunique.conformite;

import java.time.LocalDate;

/** CU-6 / CU-10 : service de contrôle gel des avoirs et PPE (API Gels des avoirs ; bouchon dans ce prototype). */
public interface ServiceSanctions {

	enum Resultat {
		AUCUNE_CORRESPONDANCE, CORRESPONDANCE_SANCTIONS, CORRESPONDANCE_PEP
	}

	/** casDeTest : résultat demandé au bouchon (pages de test), vide sinon. */
	record Identite(String nomNaissance, String prenoms, LocalDate dateNaissance, String nationalite,
			String casDeTest) {
	}

	/** Un essai ; {@link SansReponse} si le service ne répond pas en 5 secondes ou répond autre chose. */
	Resultat interroger(Identite identite);

	/** Le service n'a pas donné de résultat à cet essai. */
	class SansReponse extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public SansReponse(Throwable cause) {
			super(cause);
		}

	}

}
