package com.example.compteunique.recette;

import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-494 (PO, 30/11/2026) : résultat du prochain contrôle gel des avoirs / PPE d'une cliente, choisi sur
 * /test/scenarios et transmis au bouchon existant (CU-6, CU-10, CU-28), puis remis à « normal ». Toujours « normal »
 * en preprod et prod (interrupteur « Outils de test »).
 */
@Service
@Loggable
public class ScenariosControle {

	static final String PAGE = "/test/scenarios";

	private final ScenarioControleRepository scenarios;
	private final CompteService comptes;
	private final JournalRecette journal;
	private final DateMetier dateMetier;
	private final boolean actifs;

	public ScenariosControle(ScenarioControleRepository scenarios, CompteService comptes, JournalRecette journal,
			DateMetier dateMetier, @Value("${app.fonctionnalites.outils-test:false}") boolean actifs) {
		this.scenarios = scenarios;
		this.comptes = comptes;
		this.journal = journal;
		this.dateMetier = dateMetier;
		this.actifs = actifs;
	}

	/** Résultat choisi pour cette cliente, vide s'il est « normal » : le bouchon répond alors selon l'identité. */
	@Transactional(readOnly = true)
	public Optional<ResultatControleTest> lire(UUID customerId) {
		return actifs ? scenarios.findById(customerId).map(ScenarioControle::getResultat) : Optional.empty();
	}

	/** Page de test : choix du résultat du prochain contrôle. */
	@Transactional
	public void choisir(UUID customerId, ResultatControleTest resultat) {
		ResultatControleTest avant = lire(customerId).orElse(ResultatControleTest.NORMAL);
		if (resultat == ResultatControleTest.NORMAL) {
			scenarios.deleteById(customerId);
		} else {
			scenarios.save(new ScenarioControle(customerId, resultat, dateMetier.maintenant().toOffsetDateTime()));
		}
		journaliser(customerId, avant, resultat);
	}

	/** Contrôle terminé : le résultat choisi a servi, retour à « normal ». */
	@Transactional
	public void consommer(UUID customerId) {
		lire(customerId).ifPresent(avant -> {
			scenarios.deleteById(customerId);
			journaliser(customerId, avant, ResultatControleTest.NORMAL);
		});
	}

	private void journaliser(UUID customerId, ResultatControleTest avant, ResultatControleTest apres) {
		journal.enregistrer(PAGE, "Prochain contrôle gel/PPE de la cliente " + comptes.identifiantMasque(customerId),
				avant, apres);
	}

}
