package com.example.compteunique.versement;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.logging.Loggable;
import com.example.compteunique.versement.VersementLibreRepository.Encaissement;

/**
 * Suivi du contrat (PO 03/12/2026, « Versé le … ») : date d'encaissement d'un versement libre, telle qu'enregistrée
 * dans la fiche du versement à sa signature, par ordre créé (lecture seule).
 */
@Service
@Loggable
public class EncaissementsVersementsLibres {

	private final VersementLibreRepository versements;

	public EncaissementsVersementsLibres(VersementLibreRepository versements) {
		this.versements = versements;
	}

	@Transactional(readOnly = true)
	public Map<UUID, LocalDate> parOrdre(String numeroContrat) {
		return versements.encaissements(numeroContrat).stream()
				.collect(Collectors.toMap(Encaissement::getOrdreId, Encaissement::getDateEncaissement, (a, b) -> a));
	}

}
