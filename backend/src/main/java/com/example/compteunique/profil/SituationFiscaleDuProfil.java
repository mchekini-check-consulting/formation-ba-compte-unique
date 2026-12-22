package com.example.compteunique.profil;

import java.util.UUID;

/**
 * CU-570 : ce que le module Profil demande au module Fiscalité quand un profil est validé. Interface définie ici et
 * réalisée par Fiscalité, qui dépend déjà de Profil : pas de dépendance circulaire, chaque module n'écrit que dans son
 * schéma (ADR-001).
 */
public interface SituationFiscaleDuProfil {

	enum Etat {
		/** Interrupteur désactivé : le profil est validé comme avant la story. */
		DESACTIVEE, LISIBLE, ILLISIBLE
	}

	/** Situation affichée par l'écran du profil ; id null : aucune situation enregistrée. */
	record Affichee(Long id) {
	}

	/** Essai de lecture, à appeler avant d'ouvrir la transaction du profil : une erreur de base ici ne l'annule pas. */
	Etat etat(UUID cliente);

	/**
	 * Dans la transaction du profil : ajoute une ligne si le plafond, l'année ou la TMI ont changé. Vrai si les deux
	 * modules concordent ; faux si l'écran n'avait pas pu lire la situation (affichee null) et que les valeurs diffèrent.
	 * Refuse (tout est annulé) si une situation plus récente que celle affichée serait remplacée.
	 */
	boolean profilValide(UUID cliente, Reponses reponses, Affichee affichee);

}
