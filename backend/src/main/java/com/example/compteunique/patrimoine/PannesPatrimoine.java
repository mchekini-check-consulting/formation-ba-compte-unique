package com.example.compteunique.patrimoine;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-354 (outil de recette) : rend une source de Mon patrimoine indisponible pour une cliente (compte courant, Livret A,
 * placements, crédits), pour recetter « Montant momentanément indisponible » et « Total momentanément indisponible ».
 * Local, dev et qualif seulement (PANNES_SIMULEES) ; gardée en mémoire jusqu'à son annulation ou au redémarrage du
 * serveur, rien en base. Chaque changement est écrit au journal de recette.
 */
@Service
@Loggable
public class PannesPatrimoine {

	static final String PAGE = "/test/panne-patrimoine";

	/** Erreur de lecture simulée d'une source. */
	static class SourceIndisponible extends IllegalStateException {

		private static final long serialVersionUID = 1L;

		SourceIndisponible(Categorie source) {
			super("source " + source + " indisponible (panne simulée)");
		}
	}

	private final Map<UUID, Set<Categorie>> pannes = new ConcurrentHashMap<>();
	private final CompteService comptes;
	private final JournalRecette journal;
	private final boolean active;

	public PannesPatrimoine(CompteService comptes, JournalRecette journal,
			@Value("${app.test.pannes-simulees:false}") boolean active) {
		this.comptes = comptes;
		this.journal = journal;
		this.active = active;
	}

	/** Sources en panne pour la cliente. */
	public Set<Categorie> sources(UUID customerId) {
		Set<Categorie> copie = EnumSet.noneOf(Categorie.class);
		if (active) {
			copie.addAll(pannes.getOrDefault(customerId, Set.of()));
		}
		return copie;
	}

	/** Page de test : met en panne ou rétablit une source pour la cliente (journal de recette). */
	public void choisir(UUID customerId, Categorie source, boolean enPanne) {
		if (!active) {
			return;
		}
		Set<Categorie> enPanneAvant = pannes.computeIfAbsent(customerId, c -> ConcurrentHashMap.newKeySet());
		boolean change = enPanne ? enPanneAvant.add(source) : enPanneAvant.remove(source);
		if (change) {
			journal.enregistrer(PAGE, "Source « " + source + " » de Mon patrimoine de la cliente "
					+ comptes.identifiantMasque(customerId), etat(!enPanne), etat(enPanne));
		}
	}

	/** Lecture d'une source : erreur si elle est en panne pour la cliente. */
	void verifier(UUID customerId, Categorie source) {
		if (sources(customerId).contains(source)) {
			throw new SourceIndisponible(source);
		}
	}

	private static String etat(boolean enPanne) {
		return enPanne ? "indisponible" : "disponible";
	}

}
