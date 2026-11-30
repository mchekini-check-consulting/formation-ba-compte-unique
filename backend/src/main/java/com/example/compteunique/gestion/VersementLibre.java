package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion.Versement;
import com.example.compteunique.logging.Loggable;

/**
 * Décision PO du 30/11/2026 : versement demandé depuis /gestion, refusé tant que l'interrupteur « versement-libre » est
 * désactivé (PER-05 CU-350, AV-03 CU-332) : il créait des ordres sans débiter le compte courant. La signature d'une
 * souscription, qui débite, n'est pas concernée.
 */
@Service
@Loggable
public class VersementLibre {

	static final String INTERRUPTEUR = "versement-libre";

	private final ModeDeGestion gestion;
	private final Fonctionnalites fonctionnalites;

	public VersementLibre(ModeDeGestion gestion, Fonctionnalites fonctionnalites) {
		this.gestion = gestion;
		this.fonctionnalites = fonctionnalites;
	}

	@Transactional
	public Versement verser(String jetonSession, Produit produit, UUID id, BigDecimal montant) {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new VersementIndisponible();
		}
		return gestion.verser(jetonSession, produit, id, montant);
	}

	/** Versement libre pas encore disponible (409). */
	public static class VersementIndisponible extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public VersementIndisponible() {
			super("Les versements sur votre contrat seront bientôt disponibles.");
		}

	}

}
