package com.example.compteunique.catalogue;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Component;

/**
 * TECH-18 : en test seulement, simule un batch du catalogue bloqué (il ne tente plus aucun chargement automatique,
 * mais les contrôles continuent) pour vérifier l'alerte « batch catalogue non lancé ». Seule la page de test
 * /test/catalogue la change ; elle est absente en preprod et prod, où la simulation reste donc désactivée. Gardée en
 * mémoire (une seule instance du backend en dev et qualif) : un redémarrage la désactive.
 */
@Component
class SimulationBatch {

	private final AtomicBoolean bloque = new AtomicBoolean(false);

	boolean estBloque() {
		return bloque.get();
	}

	void bloquer(boolean valeur) {
		bloque.set(valeur);
	}

}
