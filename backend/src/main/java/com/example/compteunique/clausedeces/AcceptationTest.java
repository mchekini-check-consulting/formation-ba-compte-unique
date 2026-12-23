package com.example.compteunique.clausedeces;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratOuvert;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/** Outil de test : marque un bénéficiaire nommé comme ayant accepté, ou annule ; copie au besoin la clause initiale. */
@Service
@Loggable
@ConditionalOnProperty(name = "app.test.ordres-simules", havingValue = "true")
public class AcceptationTest {

	static final String INCONNU = "Contrat inconnu : vérifiez son numéro.";
	static final String SANS_BENEFICIAIRE = "Ce bénéficiaire n'existe pas : la clause en vigueur doit nommer des personnes.";

	private final ModeDeGestion gestion;
	private final ClausesContrat contrats;
	private final JournalRecette journal;
	private final DateMetier dateMetier;

	public AcceptationTest(ModeDeGestion gestion, ClausesContrat contrats, JournalRecette journal,
			DateMetier dateMetier) {
		this.gestion = gestion;
		this.contrats = contrats;
		this.journal = journal;
		this.dateMetier = dateMetier;
	}

	@Transactional(readOnly = true)
	public ClauseSignee lire(String numeroContrat) {
		return contrats.versions(contrat(numeroContrat)).getFirst();
	}

	@Transactional
	public ClauseSignee choisir(String numeroContrat, Integer rang, boolean accepte) {
		ContratOuvert contrat = contrat(numeroContrat);
		ClauseSignee clause = contrats.verrouillerEnVigueur(contrat);
		if (rang == null || rang < 1 || rang > clause.getBeneficiaires().size()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SANS_BENEFICIAIRE);
		}
		boolean avant = clause.getBeneficiaires().get(rang - 1).aAccepte();
		if (avant != accepte) {
			clause.accepter(rang - 1, accepte ? dateMetier.maintenant().toOffsetDateTime() : null);
			journal.enregistrer("/test/clauses-deces", "Bénéficiaire n° " + rang + ", " + contrat.numeroContrat(),
					etat(avant), etat(accepte));
		}
		return clause;
	}

	private ContratOuvert contrat(String numeroContrat) {
		return gestion.contratOuvert(numeroContrat)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INCONNU));
	}

	private static String etat(boolean accepte) {
		return accepte ? "acceptée" : "non acceptée";
	}

}
