package com.example.compteunique.clausedeces;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.gestion.ModeDeGestion.ContratOuvert;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * CU-343 / CU-620 : versions de la clause d'un contrat, de celle en vigueur à la plus ancienne. Tant qu'elle n'a jamais
 * été modifiée ni acceptée, la version 1 est lue dans la souscription signée ; un contrat sans souscription (contrat de
 * test) n'a aucun bénéficiaire désigné, depuis son ouverture.
 */
@Service
@Loggable
public class ClausesContrat {

	private final ClauseSigneeRepository clauses;
	private final ContratsSouscrits souscriptions;

	public ClausesContrat(ClauseSigneeRepository clauses, ContratsSouscrits souscriptions) {
		this.clauses = clauses;
		this.souscriptions = souscriptions;
	}

	/** Lecture seule : rien n'est copié. */
	@Transactional(readOnly = true)
	public List<ClauseSignee> versions(ContratOuvert contrat) {
		List<ClauseSignee> versions = clauses.findByNumeroContratOrderByVersionDesc(contrat.numeroContrat());
		return versions.isEmpty() ? List.of(initiale(contrat)) : versions;
	}

	/** Clause en vigueur, enregistrée dans ce module au besoin ; le contrat reste verrouillé jusqu'à la fin de l'opération. */
	@Transactional(propagation = Propagation.MANDATORY)
	public ClauseSignee verrouillerEnVigueur(ContratOuvert contrat) {
		clauses.verrouiller(contrat.numeroContrat());
		List<ClauseSignee> versions = clauses.findByNumeroContratOrderByVersionDesc(contrat.numeroContrat());
		return versions.isEmpty() ? clauses.saveAndFlush(initiale(contrat)) : versions.getFirst();
	}

	private ClauseSignee initiale(ContratOuvert contrat) {
		return souscriptions.clauseInitiale(contrat.numeroContrat())
				.map(c -> new ClauseSignee(contrat.numeroContrat(), contrat.customerId(), ClauseSignee.VERSION_INITIALE,
						c.clause(), c.signeeLe()))
				.orElseGet(() -> new ClauseSignee(contrat.numeroContrat(), contrat.customerId(),
						ClauseSignee.VERSION_INITIALE, Clause.AUCUNE, contrat.ouvertLe()));
	}

}
