package com.example.compteunique.versement;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.VersementSigne;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * CU-564 (PO 22/12/2026) : compte dans « Ma situation fiscale » les versements PER signés (souscription et versement
 * libre) qui n'y sont pas enregistrés : signés avant PER-08, ou interrupteur « situation-fiscale » désactivé. Par ordre
 * de date, au démarrage puis toutes les 5 minutes (versement signé par l'ancienne version pendant un déploiement).
 * Rejouable sans compter deux fois. Un contrat de test n'a ni souscription ni versement libre : jamais repris.
 */
@Component
public class RepriseVersementsPer {

	private static final Logger log = LoggerFactory.getLogger(RepriseVersementsPer.class);

	private final Fiscalite fiscalite;
	private final ContratsSouscrits souscrits;
	private final VersementLibreRepository versements;
	private final CompteRepository comptes;
	private final DossierRepository dossiers;

	public RepriseVersementsPer(Fiscalite fiscalite, ContratsSouscrits souscrits, VersementLibreRepository versements,
			CompteRepository comptes, DossierRepository dossiers) {
		this.fiscalite = fiscalite;
		this.souscrits = souscrits;
		this.versements = versements;
		this.comptes = comptes;
		this.dossiers = dossiers;
	}

	/** Nombre de versements repris. Une cliente en erreur est laissée pour le passage suivant, sans bloquer les autres. */
	@Scheduled(initialDelayString = "${app.fiscalite.reprise-demarrage-ms:0}",
			fixedDelayString = "${app.fiscalite.reprise-ms:300000}")
	public int executer() {
		if (!fiscalite.active()) {
			return 0;
		}
		int repris = 0;
		Set<UUID> enErreur = new HashSet<>();
		for (VersementSigne v : aReprendre()) {
			// Ses versements suivants attendent aussi : l'ordre des dates décide qui consomme le plafond.
			if (enErreur.contains(v.cliente())) {
				continue;
			}
			try {
				if (fiscalite.reprendre(v, naissance(v.cliente()))) {
					repris++;
				}
			} catch (RuntimeException e) {
				enErreur.add(v.cliente());
				MDC.put("err", e.getClass().getSimpleName());
				journaliser(() -> log.warn("reprise des versements PER : une cliente en erreur, les autres continuent"));
				MDC.remove("err");
			}
		}
		if (repris > 0) {
			int total = repris;
			journaliser(() -> log.info("reprise des versements PER : {} versements repris", total));
		}
		return repris;
	}

	private List<VersementSigne> aReprendre() {
		Set<String> souscriptions = fiscalite.referencesSignees(Origine.SOUSCRIPTION);
		Set<String> libres = fiscalite.referencesSignees(Origine.VERSEMENT_LIBRE);
		return Stream.concat(
				souscrits.premiersVersementsPer().stream().filter(v -> !souscriptions.contains(v.reference())),
				versements.versementsPerSignes().stream().filter(v -> !libres.contains(v.reference())))
				.sorted(Comparator.comparing(VersementSigne::encaissement).thenComparing(VersementSigne::signeLe))
				.toList();
	}

	private LocalDate naissance(UUID cliente) {
		return comptes.findByCustomerId(cliente).stream().findFirst().map(Compte::getDossierId)
				.flatMap(dossiers::findById).map(Dossier::getDateNaissance).orElseThrow(CompteInaccessibleException::new);
	}

	private static void journaliser(Runnable ligne) {
		MDC.put("layer", "service");
		try {
			ligne.run();
		} finally {
			MDC.remove("layer");
		}
	}

}
