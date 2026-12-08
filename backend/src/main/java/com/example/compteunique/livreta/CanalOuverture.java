package com.example.compteunique.livreta;

/** CU-297 : point d'entrée de l'ouverture d'un Livret A. */
public enum CanalOuverture {
	/** Bouton « Ouvrir mon Livret A » de l'espace client. */
	ESPACE_CLIENT,
	/** Parcours du site public (CU-27) : présentation du Livret A, connexion, puis ouverture. */
	SITE
}
