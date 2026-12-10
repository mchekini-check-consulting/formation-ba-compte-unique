package com.example.compteunique.recette;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.logging.NatureEchec;

/**
 * CU-543, scénario 3 (PO 09/12/2026) : panne simulée du prochain versement libre d'une cliente, pour vérifier qu'un
 * bug inattendu apparaît en error dans Grafana (code 500, route, type d'erreur, identifiant de demande) et que la
 * cliente voit le message générique.
 *
 * <ul>
 * <li>Local, dev et qualif seulement (PANNES_SIMULEES dans helm.yaml) : ailleurs, rien n'est jamais armé.</li>
 * <li>La panne arrive avant le débit, dans la transaction de la signature : tout est annulé, ni débit ni versement
 * signé.</li>
 * <li>Elle ne vaut que pour le prochain versement de la cliente choisie, puis s'arrête toute seule.</li>
 * <li>Gardée en mémoire (CU-543 règle 7 : rien en base) : un redémarrage du serveur la désarme.</li>
 * </ul>
 */
@Service
@Loggable
public class PanneVersement {

	static final String PAGE = "/test/panne-versement";

	private final Set<UUID> armees = ConcurrentHashMap.newKeySet();
	private final CompteService comptes;
	private final JournalRecette journal;
	private final boolean active;

	public PanneVersement(CompteService comptes, JournalRecette journal,
			@Value("${app.test.pannes-simulees:false}") boolean active) {
		this.comptes = comptes;
		this.journal = journal;
		this.active = active;
	}

	/** Erreur inattendue simulée : ni refus métier ni message prévu, la cliente voit le message générique. */
	public static class PanneSimulee extends IllegalStateException implements NatureEchec {

		private static final long serialVersionUID = 1L;

		PanneSimulee() {
			super("panne simulée (outil de recette CU-543)");
		}

		/** Échec technique : « versement en échec » sur la ligne de l'action (PO 10/12/2026). */
		@Override
		public boolean technique() {
			return true;
		}

		/** Sa propre ligne « … : echec » reste en debug (PO 10/12/2026). */
		@Override
		public boolean simulee() {
			return true;
		}
	}

	public boolean armee(UUID customerId) {
		return active && armees.contains(customerId);
	}

	/** Page de test : arme ou annule la panne du prochain versement de la cliente (journal de recette). */
	@Transactional
	public void choisir(UUID customerId, boolean armer) {
		if (!active) {
			return;
		}
		boolean avant = armees.contains(customerId);
		if (armer) {
			armees.add(customerId);
		} else {
			armees.remove(customerId);
		}
		if (avant != armer) {
			journal.enregistrer(PAGE, "Panne du prochain versement libre de la cliente "
					+ comptes.identifiantMasque(customerId), etat(avant), etat(armer));
		}
	}

	/** Signature d'un versement libre, avant le débit : panne armée → désarmée, puis erreur inattendue. */
	public void declencherSiArmee(UUID customerId) {
		if (active && armees.remove(customerId)) {
			throw new PanneSimulee();
		}
	}

	private static String etat(boolean armee) {
		return armee ? "armée" : "aucune";
	}

}
