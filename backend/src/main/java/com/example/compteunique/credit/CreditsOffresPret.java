package com.example.compteunique.credit;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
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

	/**
	 * Jour de signature (CU-369, acceptee_le), à Paris. Une offre acceptée sans date ne devrait pas exister : la
	 * rubrique Crédits devient alors indisponible, jamais de date fausse.
	 */
	static LocalDate signeLe(OffrePret offre) {
		if (offre.getAccepteeLe() == null) {
			throw new IllegalStateException("offre acceptée sans date de signature");
		}
		return DateMetier.heureDeParis(offre.getAccepteeLe()).toLocalDate();
	}

}
