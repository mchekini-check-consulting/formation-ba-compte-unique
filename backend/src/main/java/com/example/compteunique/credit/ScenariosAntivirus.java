package com.example.compteunique.credit;

import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-619 : résultat du prochain contrôle antivirus simulé d'une cliente, choisi sur /test/scenarios. Il sert une fois, puis
 * revient à « aucun virus ». Absent en preprod et prod (interrupteur « Outils de test »).
 */
@Service
@Loggable
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class ScenariosAntivirus {

	private final ScenarioAntivirusRepository scenarios;
	private final DossierImmobilierRepository dossiers;
	private final CompteService comptes;
	private final JournalRecette journal;
	private final DateMetier dateMetier;

	public ScenariosAntivirus(ScenarioAntivirusRepository scenarios, DossierImmobilierRepository dossiers,
			CompteService comptes, JournalRecette journal, DateMetier dateMetier) {
		this.scenarios = scenarios;
		this.dossiers = dossiers;
		this.comptes = comptes;
		this.journal = journal;
		this.dateMetier = dateMetier;
	}

	@Transactional(readOnly = true)
	public Resultat lire(UUID cliente) {
		return scenarios.findById(cliente).map(ScenarioAntivirus::getResultat).orElse(Resultat.AUCUN_VIRUS);
	}

	@Transactional
	public void choisir(UUID cliente, Resultat resultat) {
		Resultat avant = lire(cliente);
		if (resultat == Resultat.AUCUN_VIRUS) {
			scenarios.deleteById(cliente);
		} else {
			scenarios.save(new ScenarioAntivirus(cliente, resultat, dateMetier.maintenant().toOffsetDateTime()));
		}
		journaliser(cliente, avant, resultat);
	}

	/** Le contrôle a lieu : le résultat choisi a servi. */
	@Transactional
	public Resultat consommer(UUID cliente) {
		Resultat resultat = lire(cliente);
		if (resultat != Resultat.AUCUN_VIRUS) {
			scenarios.deleteById(cliente);
			journaliser(cliente, resultat, Resultat.AUCUN_VIRUS);
		}
		return resultat;
	}

	/** Le choix porte sur la cliente : tous ses dossiers sont cités. */
	private void journaliser(UUID cliente, Resultat avant, Resultat apres) {
		String numeros = dossiers.findByCustomerIdOrderByIdDesc(cliente).stream().map(d -> String.valueOf(d.getId()))
				.collect(Collectors.joining(", "));
		journal.enregistrer("/test/scenarios", "Antivirus simulé, prochain contrôle : cliente "
				+ comptes.identifiantMasque(cliente) + ", dossier " + (numeros.isEmpty() ? "aucun" : numeros), avant, apres);
	}

}
