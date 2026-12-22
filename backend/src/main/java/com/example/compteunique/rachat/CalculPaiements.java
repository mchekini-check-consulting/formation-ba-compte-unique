package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.evenements.MessageEvenement;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.StatutOrdre;
import com.example.compteunique.rachat.EstimationRachat.Resultat;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.registre.Registre.RachatExecute;

/**
 * AV-11 (CU-340) : après chaque nuit, un paiement par rachat, sur le total des supports vendus cette nuit-là. Démarre à
 * « positions calculées » (module Registre) : tous les mouvements de la nuit sont alors enregistrés, quel que soit leur
 * ordre d'arrivée. La valeur et les primes d'avant le rachat sont relues dans l'historique du registre. Le virement est
 * fait ensuite, hors de cette transaction ({@link VirementsRachats}).
 */
@Service
@Loggable
public class CalculPaiements {

	static final String MODULE = "rachat";
	static final String ORIGINE_ALERTE = "Paiement des rachats";
	static final String POSITIONS_CALCULEES = "PositionsCalculees";

	private final DemandeRachatRepository demandes;
	private final PaiementRepository paiements;
	private final AnneeFiscaleRepository annees;
	private final EstimationRachat estimation;
	private final OrdresService ordres;
	private final OrdresExecutes executions;
	private final Registre registre;
	private final AlertesEquipe alertes;
	private final Evenements evenements;
	private final ConfigurationKafka configuration;
	private final DateMetier dateMetier;

	@SuppressWarnings("java:S107") // un lecteur de module qui appelle plusieurs fonctions publiques (ADR-001)
	public CalculPaiements(DemandeRachatRepository demandes, PaiementRepository paiements, AnneeFiscaleRepository annees,
			EstimationRachat estimation, OrdresService ordres, OrdresExecutes executions, Registre registre,
			AlertesEquipe alertes, Evenements evenements, ConfigurationKafka configuration, DateMetier dateMetier) {
		this.demandes = demandes;
		this.paiements = paiements;
		this.annees = annees;
		this.estimation = estimation;
		this.ordres = ordres;
		this.executions = executions;
		this.registre = registre;
		this.alertes = alertes;
		this.evenements = evenements;
		this.configuration = configuration;
		this.dateMetier = dateMetier;
	}

	@KafkaListener(id = "rachat-paiements", topics = "#{@configurationKafka.nomDe('MOUVEMENTS')}",
			groupId = "#{@configurationKafka.groupe('" + MODULE + "')}")
	@Transactional
	@LogMetier(message = "paiements de rachats calculés", messageEchec = "calcul des paiements de rachats en échec")
	public void recevoir(ConsumerRecord<String, String> message) {
		MessageEvenement evenement = MessageEvenement.lire(message.value());
		if (!POSITIONS_CALCULEES.equals(evenement.type())
				|| !evenements.premiereFois(configuration.groupe(MODULE), evenement.id())) {
			Activite.sansLigne();
			return;
		}
		Activite.date(evenement.date());
		int calcules = calculer(evenement.date());
		Activite.nombre(calcules);
		if (calcules == 0) {
			Activite.sansLigne();
		}
	}

	/** Paiements des ventes de cette nuit, et de celles d'avant restées sans paiement ; renvoie leur nombre. */
	@Transactional
	public int calculer(LocalDate jour) {
		paiements.reprendre(jour);
		int calcules = 0;
		for (DemandeRachat demande : demandes.aPayer()) {
			calcules += calculer(demande, jour);
		}
		return calcules;
	}

	private int calculer(DemandeRachat demande, LocalDate jour) {
		Set<UUID> aPayer = demande.getLignes().stream().map(DemandeRachat.Ligne::getOrdreId)
				.collect(Collectors.toCollection(HashSet::new));
		List<Paiement> deja = paiements.findByRachatIdOrderByJourExecution(demande.getId());
		deja.forEach(p -> aPayer.removeAll(p.getOrdres()));
		List<RachatExecute> ventes = registre.rachats(demande.getNumeroContrat(), jour);
		Map<UUID, UUID> ordreDe = executions
				.ordresDesEvenements(ventes.stream().map(RachatExecute::evenementOrigine).toList());
		Map<LocalDate, List<RachatExecute>> parNuit = ventes.stream()
				.filter(v -> aPayer.contains(ordreDe.get(v.evenementOrigine())))
				.collect(Collectors.groupingBy(RachatExecute::dateMetier, TreeMap::new, Collectors.toList()));
		Map<UUID, Ordre> etats = ordres.ordres(aPayer);
		aPayer.removeAll(parNuit.values().stream().flatMap(List::stream).map(v -> ordreDe.get(v.evenementOrigine()))
				.collect(Collectors.toSet()));
		if (aPayer.stream().map(etats::get).anyMatch(o -> o != null && o.getStatut() == StatutOrdre.EXECUTE)) {
			alertes.signalerUneFois(ORIGINE_ALERTE, "Rachat exécuté mais absent du registre des mouvements : contrat "
					+ demande.getNumeroContrat() + ", rachat " + demande.getId() + ". Virement en attente.");
			return 0;
		}
		parNuit.forEach((nuit, vendus) -> {
			if (nuit.isBefore(jour)) {
				alertes.signaler(ORIGINE_ALERTE, "Virement d'un rachat exécuté le " + nuit + " repris le " + jour
						+ " : contrat " + demande.getNumeroContrat() + ".");
			}
			payer(demande, nuit, vendus, ventes, ordreDe);
		});
		// Un ordre absent (purge de test) ou annulé ne sera jamais payé.
		if (aPayer.stream().map(etats::get)
				.noneMatch(o -> o != null && StatutOrdre.EN_COURS_D_EXECUTION.contains(o.getStatut()))) {
			demande.traiter(maintenant());
			if (deja.isEmpty() && parNuit.isEmpty()) {
				libererOption(demande);
			}
		}
		return parNuit.size();
	}

	/** Un seul calcul fiscal, sur le total de la nuit, puis figé. */
	private void payer(DemandeRachat demande, LocalDate nuit, List<RachatExecute> vendus, List<RachatExecute> ventes,
			Map<UUID, UUID> ordreDe) {
		Set<UUID> evenementsVendus = evenementsDe(vendus);
		var situation = registre.situationAvant(demande.getNumeroContrat(), evenementsVendus,
				rachatsAvant(demande, nuit, ventes, ordreDe)).orElseThrow();
		BigDecimal montant = vendus.stream().map(RachatExecute::montant).reduce(BigDecimal.ZERO, BigDecimal::add);
		LocalDate execution = vendus.stream().map(RachatExecute::dateValeur).max(Comparator.naturalOrder())
				.orElseThrow();
		AnneeFiscale annee = Rachats.verrouiller(annees, demande.getCustomerId(), execution.getYear());
		Resultat resultat = estimation.reel(demande, montant, situation, annee, execution);
		annee.utiliser(resultat.prelevements().abattementUtilise());
		if (resultat.option() != null) {
			annee.fixer(resultat.option(), demande.getId());
		}
		paiements.saveAndFlush(new Paiement(demande.getId(), nuit,
				vendus.stream().map(v -> ordreDe.get(v.evenementOrigine())).collect(Collectors.toSet()), montant,
				situation, resultat.prelevements(), resultat.option(), maintenant()));
	}

	/** Ventes de la même nuit des rachats signés avant celui-ci : comptées d'abord. */
	private Set<UUID> rachatsAvant(DemandeRachat demande, LocalDate nuit, List<RachatExecute> ventes,
			Map<UUID, UUID> ordreDe) {
		Set<UUID> ordresAvant = new HashSet<>();
		for (DemandeRachat autre : demandes.signesDuContrat(demande.getNumeroContrat())) {
			if (autre.getId().equals(demande.getId())) {
				break;
			}
			autre.getLignes().forEach(l -> ordresAvant.add(l.getOrdreId()));
		}
		return evenementsDe(ventes.stream().filter(v -> v.dateMetier().equals(nuit)
				&& ordresAvant.contains(ordreDe.get(v.evenementOrigine()))).toList());
	}

	private static Set<UUID> evenementsDe(Collection<RachatExecute> ventes) {
		return ventes.stream().map(RachatExecute::evenementOrigine).collect(Collectors.toSet());
	}

	/**
	 * PO 22/12/2026 : rachat entièrement rejeté, l'option qu'il avait fixée est libérée ; elle reste si un autre rachat
	 * signé la même année l'a reprise.
	 */
	private void libererOption(DemandeRachat rejetee) {
		for (AnneeFiscale annee : annees.findByOptionRachatId(rejetee.getId())) {
			OptionFiscale option = annee.getOptionFiscale();
			annee.liberer();
			List<DemandeRachat> autres = new ArrayList<>(demandes.signes(rejetee.getCustomerId()));
			autres.removeIf(d -> d.getId().equals(rejetee.getId()) || d.getOptionFiscale() == null
					|| d.getDateExecutionPrevue().getYear() != annee.getCle().annee() || entierementRejetee(d));
			autres.stream().findFirst().ifPresent(d -> annee.fixer(option, d.getId()));
		}
	}

	private boolean entierementRejetee(DemandeRachat d) {
		return d.getTraiteLe() != null && paiements.findByRachatIdOrderByJourExecution(d.getId()).isEmpty();
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
