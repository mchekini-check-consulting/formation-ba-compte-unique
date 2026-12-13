package com.example.compteunique.recette;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Outils de recette (PO, 13/12/2026) : selfies du bouchon d'identification (bouchons-identite), pour « Passer la
 * vérification de présence ». Une erreur d'appel lève {@link SansReponse}.
 */
public interface BouchonSelfie {

	/** Dossier dont la pièce est vérifiée, sans selfie conclusif. */
	record EnAttente(String dossierId, OffsetDateTime pieceVerifieeLe) {
	}

	List<EnAttente> presencesEnAttente();

	/** Enregistre un selfie conforme (code de test SELFIE_CONFORME) ; renvoie le résultat du bouchon. */
	String selfieConforme(String dossierId);

	/** Le bouchon n'est pas configuré ou ne répond pas. */
	class SansReponse extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public SansReponse(Throwable cause) {
			super("bouchon d'identification sans réponse", cause);
		}

	}

}
