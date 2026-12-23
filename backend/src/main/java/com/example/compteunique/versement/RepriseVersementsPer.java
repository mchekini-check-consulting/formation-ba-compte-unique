package com.example.compteunique.versement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.VersementRembourse;
import com.example.compteunique.fiscalite.Fiscalite.VersementSigne;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * CU-564 (PO 22/12/2026) : compte dans « Ma situation fiscale » les versements PER signés (souscription et versement
 * libre) qui n'y sont pas enregistrés : signés avant PER-08, ou interrupteur « situation-fiscale » désactivé. Par ordre
 * de date, au démarrage puis toutes les 5 minutes (versement signé par l'ancienne version pendant un déploiement).
 * Rejouable sans compter deux fois. Un contrat de test n'a ni souscription ni versement libre : jamais repris.
 * CU-569 (PO 23/12/2026) : compte aussi les remboursements des versements rejetés, juste après chacun puis à chaque
 * passage. Signatures et remboursements d'une cliente sont traités par ordre de date : un versement repris ne profite du
 * plafond libéré que si le remboursement précède sa signature.
 */
@Component
public class RepriseVersementsPer {

	private static final Logger log = LoggerFactory.getLogger(RepriseVersementsPer.class);

	private final Fiscalite fiscalite;
	private final ContratsSouscrits souscrits;
	private final VersementLibreRepository versements;
	private final RemboursementRepository remboursements;
	private final CompteRepository comptes;
	private final DossierRepository dossiers;

	public RepriseVersementsPer(Fiscalite fiscalite, ContratsSouscrits souscrits, VersementLibreRepository versements,
			RemboursementRepository remboursements, CompteRepository comptes, DossierRepository dossiers) {
		this.fiscalite = fiscalite;
		this.souscrits = souscrits;
		this.versements = versements;
		this.remboursements = remboursements;
		this.comptes = comptes;
		this.dossiers = dossiers;
	}

	/** Signature ou remboursement à compter ; l'action rend vrai si quelque chose a été enregistré. */
	private record Etape(UUID cliente, LocalDate jour, OffsetDateTime le, boolean signature, BooleanSupplier action) {
	}

	/**
	 * Remboursement enregistré : après sa transaction et hors d'elle, une erreur du calcul fiscal ne peut donc ni
	 * l'empêcher ni l'annuler ; elle est rattrapée au passage suivant.
	 */
	@TransactionalEventListener(Remboursement.class)
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void apresRemboursement() {
		try {
			executer();
		} catch (RuntimeException e) {
			avertir(e, "remboursement d'un versement PER : calcul fiscal reporté au passage suivant");
		}
	}

	/** Nombre de versements repris. Une cliente en erreur est laissée pour le passage suivant, sans bloquer les autres. */
	@Scheduled(initialDelayString = "${app.fiscalite.reprise-demarrage-ms:0}",
			fixedDelayString = "${app.fiscalite.reprise-ms:300000}")
	public int executer() {
		if (!fiscalite.active()) {
			return 0;
		}
		int repris = 0;
		int rembourses = 0;
		Set<UUID> enErreur = new HashSet<>();
		for (Etape etape : etapes()) {
			// Ses étapes suivantes attendent aussi : l'ordre des dates décide qui consomme le plafond.
			if (enErreur.contains(etape.cliente())) {
				continue;
			}
			try {
				if (etape.action().getAsBoolean()) {
					repris += etape.signature() ? 1 : 0;
					rembourses += etape.signature() ? 0 : 1;
				}
			} catch (RuntimeException e) {
				enErreur.add(etape.cliente());
				avertir(e, "reprise des versements PER : une cliente en erreur, les autres continuent");
			}
		}
		if (repris > 0) {
			int total = repris;
			journaliser(() -> log.info("reprise des versements PER : {} versements repris", total));
		}
		if (rembourses > 0) {
			int total = rembourses;
			journaliser(() -> log.info("reprise des versements PER : {} remboursements comptés", total));
		}
		return repris;
	}

	private List<Etape> etapes() {
		List<VersementSigne> souscriptions = souscrits.premiersVersementsPer();
		return Stream.of(
				aReprendre(souscriptions).map(v -> new Etape(v.cliente(), v.encaissement(), v.signeLe(), true,
						() -> fiscalite.reprendre(v, naissance(v.cliente())))),
				aCompter(Origine.SOUSCRIPTION, premiersVersementsRembourses(souscriptions)),
				aCompter(Origine.VERSEMENT_LIBRE, versements.versementsPerRembourses()))
				.flatMap(e -> e).sorted(Comparator.comparing(Etape::jour).thenComparing(Etape::le)).toList();
	}

	private Stream<VersementSigne> aReprendre(List<VersementSigne> premiers) {
		Set<String> souscriptions = fiscalite.referencesSignees(Origine.SOUSCRIPTION);
		Set<String> libres = fiscalite.referencesSignees(Origine.VERSEMENT_LIBRE);
		return Stream.concat(
				premiers.stream().filter(v -> !souscriptions.contains(v.reference())),
				versements.versementsPerSignes().stream().filter(v -> !libres.contains(v.reference())));
	}

	/** Remboursements pas encore comptés, chacun avec le total remboursé de son versement à cette date. */
	private Stream<Etape> aCompter(Origine origine, List<VersementRembourse> faits) {
		Map<String, BigDecimal> comptes = fiscalite.remboursementsComptes(origine);
		Map<String, BigDecimal> totaux = new HashMap<>();
		Stream.Builder<Etape> etapes = Stream.builder();
		faits.stream().sorted(Comparator.comparing(VersementRembourse::le)).forEach(r -> {
			BigDecimal total = totaux.merge(r.reference(), r.montant(), BigDecimal::add);
			if (total.compareTo(comptes.getOrDefault(r.reference(), BigDecimal.ZERO)) > 0) {
				etapes.add(new Etape(r.cliente(), DateMetier.heureDeParis(r.le()).toLocalDate(), r.le(), false,
						() -> fiscalite.rembourser(r.cliente(), origine, r.reference(), total)));
			}
		});
		return etapes.build();
	}

	private List<VersementRembourse> premiersVersementsRembourses(List<VersementSigne> premiers) {
		Map<String, VersementSigne> parContrat = premiers.stream()
				.collect(Collectors.toMap(VersementSigne::numeroContrat, v -> v, (a, b) -> a));
		return remboursements.findByStatutIn(List.of(Remboursement.REMBOURSE, Remboursement.REPRIS_D6)).stream()
				.filter(r -> parContrat.containsKey(r.getNumeroContrat())
						&& souscrits.estDuPremierVersement(r.getNumeroContrat(), r.getOrdreId()))
				.map(r -> {
					VersementSigne v = parContrat.get(r.getNumeroContrat());
					return new VersementRembourse(v.cliente(), v.origine(), v.reference(), r.getMontant(), r.getLe());
				}).toList();
	}

	private LocalDate naissance(UUID cliente) {
		return comptes.findByCustomerId(cliente).stream().findFirst().map(Compte::getDossierId)
				.flatMap(dossiers::findById).map(Dossier::getDateNaissance).orElseThrow(CompteInaccessibleException::new);
	}

	private static void avertir(RuntimeException e, String message) {
		MDC.put("err", e.getClass().getSimpleName());
		journaliser(() -> log.warn(message));
		MDC.remove("err");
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
