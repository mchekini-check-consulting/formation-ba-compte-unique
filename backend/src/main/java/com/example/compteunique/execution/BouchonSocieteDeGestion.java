package com.example.compteunique.execution;

import java.math.BigDecimal;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;

/**
 * CU-377 : société de gestion simulée. Elle accepte, ou rejette parce que le support est suspendu, selon le scénario
 * choisi sur /test/execution et enregistré en base (décision PO du 29/11/2026, D8) : l'exécution de nuit ne peut pas
 * lire un choix gardé dans un navigateur. Hors local, dev et qualif (app.test.execution-simulee = false) : toujours
 * acceptation.
 */
@Component
class BouchonSocieteDeGestion implements SocieteDeGestion {

	static final String SUSPENDU = "Support suspendu par la société de gestion";

	/** Réponses simulées. */
	enum ReponseSimulee {
		ACCEPTATION, SUPPORT_SUSPENDU
	}

	/** Scénario actif ; codeIsin vide : tous les supports. */
	record Scenario(ReponseSimulee reponse, String codeIsin) {
	}

	private final ScenarioSocieteGestionRepository scenarios;
	private final DateMetier dateMetier;
	private final boolean simulable;

	@Autowired
	BouchonSocieteDeGestion(ScenarioSocieteGestionRepository scenarios, DateMetier dateMetier,
			@Value("${app.test.execution-simulee:false}") boolean simulable) {
		this.scenarios = scenarios;
		this.dateMetier = dateMetier;
		this.simulable = simulable;
	}

	@Override
	public Reponse transmettre(String codeIsin, Sens sens, BigDecimal montant) {
		return estSuspendu(codeIsin) ? Reponse.rejeter(SUSPENDU) : Reponse.accepter();
	}

	@Override
	public boolean estSuspendu(String codeIsin) {
		Scenario actif = scenario();
		return actif.reponse() == ReponseSimulee.SUPPORT_SUSPENDU
				&& (actif.codeIsin() == null || actif.codeIsin().equals(codeIsin));
	}

	/** Scénario actif (acceptation par défaut, et toujours hors environnement de test). */
	Scenario scenario() {
		if (!simulable) {
			return new Scenario(ReponseSimulee.ACCEPTATION, null);
		}
		return scenarios.findById(ScenarioSocieteGestion.ID_UNIQUE)
				.map(s -> new Scenario(s.getReponse(), s.getCodeIsin()))
				.orElseGet(() -> new Scenario(ReponseSimulee.ACCEPTATION, null));
	}

	/** Page de test seulement (absente en preprod et prod). */
	@Transactional
	public void choisir(Scenario scenario) {
		ScenarioSocieteGestion enBase = scenarios.findById(ScenarioSocieteGestion.ID_UNIQUE)
				.orElseGet(ScenarioSocieteGestion::new);
		String isin = scenario.codeIsin() == null || scenario.codeIsin().isBlank() ? null
				: scenario.codeIsin().strip().toUpperCase(java.util.Locale.ROOT);
		enBase.choisir(scenario.reponse(), isin, dateMetier.maintenant().toOffsetDateTime());
		scenarios.save(enBase);
	}

}
