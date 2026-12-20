package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * CU-354 (vue 360, choix BA du 18/12/2026) : crédits d'une cliente, tels que les autres modules les voient. Aujourd'hui
 * : crédits signés, en attente de versement des fonds (CU-369). CU-370 (rétractation), CU-371 (versement des fonds) et
 * CU-372 (échéancier) compléteront cette lecture (statut, capital restant dû, mensualité, prochaine échéance) sans
 * changer ceux qui la lisent.
 */
public interface CreditsCliente {

	enum StatutCredit {
		/** Signé, fonds pas encore versés : affiché, pas compté dans les dettes. */
		EN_ATTENTE_DES_FONDS,
		/** Fonds versés : dette = capital restant dû selon l'échéancier (CU-371, CU-372). */
		FONDS_VERSES,
		/** La cliente s'est rétractée (CU-370) : plus affiché. */
		RETRACTE
	}

	/**
	 * Un crédit de la cliente. finRetractation : date de signature + délai de rétractation. capitalRestantDu et
	 * prochaineEcheance : vides tant que les fonds ne sont pas versés.
	 */
	record Credit(String reference, StatutCredit statut, BigDecimal montantEmprunte, LocalDate signeLe,
			LocalDate finRetractation, BigDecimal capitalRestantDu, BigDecimal mensualite, LocalDate prochaineEcheance) {

		/** Crédit signé le jour donné, fonds pas encore versés. */
		public static Credit enAttenteDesFonds(String reference, BigDecimal montantEmprunte, BigDecimal mensualite,
				LocalDate signeLe, int delaiRetractationJours) {
			return new Credit(reference, StatutCredit.EN_ATTENTE_DES_FONDS, montantEmprunte, signeLe,
					signeLe.plusDays(delaiRetractationJours), null, mensualite, null);
		}
	}

	/** Crédits de la cliente, du plus ancien au plus récent. */
	List<Credit> credits(UUID customerId);

}
