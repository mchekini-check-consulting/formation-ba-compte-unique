package com.example.compteunique.logging;

/**
 * CU-543 (PO 10/12/2026) : nature d'une erreur de l'application, pour la ligne de l'action. Par défaut, une erreur de
 * l'application est un refus métier (« versement refusé », avec son motif) et une erreur de Java, de Spring ou de la
 * base est un échec technique (« versement en échec », avec err). Une erreur de l'application qui est en réalité une
 * panne (service indisponible, panne simulée) le déclare ici.
 */
public interface NatureEchec {

	/** true : échec technique (« … en échec ») ; false : refus métier (« … refusé »). */
	boolean technique();

	/** true : panne simulée par un outil de recette ; sa propre ligne « … : echec » reste en debug. */
	default boolean simulee() {
		return false;
	}

}
