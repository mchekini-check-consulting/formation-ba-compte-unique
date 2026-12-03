package com.example.compteunique.suivi;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.souscription.ContratsSouscrits;
import com.example.compteunique.versement.EncaissementsVersementsLibres;

/**
 * Suivi du contrat (PO 03/12/2026, « Versé le … ») : date d'encaissement d'un versement, lue à sa source, en lecture
 * seule. Versement libre : date d'encaissement de sa fiche ; versement initial : date de signature de la souscription ;
 * en dernier recours : date de demande de l'ordre. Un mouvement du registre retrouve son ordre par l'événement
 * « ordre exécuté » qui l'a créé.
 */
@Component
class DatesDeVersement {

	private final OrdresExecutes executions;
	private final EncaissementsVersementsLibres libres;
	private final ContratsSouscrits souscrits;
	private final OrdresService ordres;

	DatesDeVersement(OrdresExecutes executions, EncaissementsVersementsLibres libres, ContratsSouscrits souscrits,
			OrdresService ordres) {
		this.executions = executions;
		this.libres = libres;
		this.souscrits = souscrits;
		this.ordres = ordres;
	}

	/** Ordre d'origine de chaque événement « ordre exécuté » connu. */
	Map<UUID, UUID> ordresDesEvenements(Collection<UUID> evenements) {
		return evenements.isEmpty() ? Map.of() : executions.ordresDesEvenements(evenements);
	}

	/** Dates d'encaissement des versements d'un contrat, à interroger par ordre. */
	Encaissements du(String numeroContrat) {
		return new Encaissements(numeroContrat, libres.parOrdre(numeroContrat),
				ordres.demandesDesVersements(numeroContrat));
	}

	/** Dates d'encaissement d'un contrat. */
	final class Encaissements {

		private final String numeroContrat;
		private final Map<UUID, LocalDate> libresParOrdre;
		private final Map<UUID, OffsetDateTime> demandes;

		private Encaissements(String numeroContrat, Map<UUID, LocalDate> libresParOrdre,
				Map<UUID, OffsetDateTime> demandes) {
			this.numeroContrat = numeroContrat;
			this.libresParOrdre = libresParOrdre;
			this.demandes = demandes;
		}

		/** Date d'encaissement du versement qui a créé cet ordre ; vide si l'ordre est inconnu. */
		Optional<LocalDate> de(UUID ordreId) {
			if (ordreId == null) {
				return Optional.empty();
			}
			LocalDate libre = libresParOrdre.get(ordreId);
			if (libre != null) {
				return Optional.of(libre);
			}
			return souscrits.encaissementDuPremierVersement(numeroContrat, ordreId)
					.or(() -> Optional.ofNullable(demandes.get(ordreId))
							.map(d -> DateMetier.heureDeParis(d).toLocalDate()));
		}
	}

}
