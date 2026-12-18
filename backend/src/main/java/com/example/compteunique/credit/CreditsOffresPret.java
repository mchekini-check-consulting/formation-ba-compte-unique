package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.logging.Loggable;

/**
 * CU-354 : crédits lus dans les offres de prêt. Une offre acceptée et signée (statut ACCEPTEE, CU-369) est un crédit
 * en attente de versement des fonds. Une offre envoyée, bloquée ou expirée n'est pas un crédit.
 */
@Service
@Loggable
public class CreditsOffresPret implements CreditsCliente {

	/** Statut d'une offre signée (CU-369). */
	static final String ACCEPTEE = "ACCEPTEE";

	private final OffrePretRepository offres;
	private final int delaiRetractationJours;

	public CreditsOffresPret(OffrePretRepository offres,
			@Value("${app.credit.delai-retractation-jours:14}") int delaiRetractationJours) {
		this.offres = offres;
		this.delaiRetractationJours = delaiRetractationJours;
	}

	@Override
	@Transactional(readOnly = true)
	public List<Credit> credits(UUID customerId) {
		return offres.findByCustomerIdOrderByIdAsc(customerId).stream().filter(o -> ACCEPTEE.equals(o.getStatut()))
				.map(o -> Credit.enAttenteDesFonds(String.valueOf(o.getId()), o.getMontant(), o.getMensualite(),
						signeLe(o), delaiRetractationJours))
				.toList();
	}

	// shortcut: la date de signature (acceptee_le) arrive avec CU-369 (PR 115) ; sur main aucune offre n'est ACCEPTEE.
	// À la fusion de la PR 115, renvoyer DateMetier.heureDeParis(offre.getAccepteeLe()).toLocalDate().
	// D'ici là, une offre acceptée sans date rend la rubrique Crédits indisponible : jamais de date fausse.
	static LocalDate signeLe(OffrePret offre) {
		throw new IllegalStateException("date de signature de l'offre pas encore disponible (CU-369)");
	}

}
