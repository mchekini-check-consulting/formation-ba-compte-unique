package com.example.compteunique.credit;

import java.util.UUID;

/** CU-604 : contrôle d'un fichier avant de l'enregistrer. Sans antivirus déclaré dans l'application, aucun dépôt n'est possible. */
public interface Antivirus {

	enum Resultat {
		AUCUN_VIRUS, VIRUS_TROUVE, INDISPONIBLE
	}

	/** Une panne ou une absence de réponse est « indisponible », jamais « aucun virus ». */
	Resultat controler(UUID cliente, byte[] contenu);

}
