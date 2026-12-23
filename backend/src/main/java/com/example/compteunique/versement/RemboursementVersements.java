package com.example.compteunique.versement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.evenements.MessageEvenement;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * Décision PO V9 du 02/12/2026 (remplace l'alerte D6 « à rembourser à la main ») : un versement débité du compte
 * courant puis rejeté à l'exécution (versement libre ou premier versement de la souscription) est remboursé
 * automatiquement sur le compte courant, une seule fois, même si la chaîne est relancée ou le message reçu deux fois.
 * Un ordre d'un contrat de test n'a rien débité : rien à rembourser. Remboursement impossible : alerte à l'équipe.
 */
@Service
@Loggable
public class RemboursementVersements {

	static final String MODULE = "versement";
	static final String ORIGINE_ALERTE = "Remboursement des versements";
	static final String REJETE = "OrdreRejete";
	static final String VERSEMENT = "VERSEMENT";
	private static final int MOTIF_LONGUEUR_MAX = 500;

	private final RemboursementRepository remboursements;
	private final VersementLibreRepository versements;
	private final ContratsSouscrits souscrits;
	private final ModeDeGestion gestion;
	private final CompteRepository comptes;
	private final MouvementRepository mouvements;
	private final AlertesEquipe alertes;
	private final Evenements evenements;
	private final ConfigurationKafka configuration;
	private final DateMetier dateMetier;
	private final ApplicationEventPublisher signaux;

	@SuppressWarnings("java:S107") // un lecteur de module qui appelle plusieurs fonctions publiques (ADR-001)
	public RemboursementVersements(RemboursementRepository remboursements, VersementLibreRepository versements,
			ContratsSouscrits souscrits, ModeDeGestion gestion, CompteRepository comptes, MouvementRepository mouvements,
			AlertesEquipe alertes, Evenements evenements, ConfigurationKafka configuration, DateMetier dateMetier,
			ApplicationEventPublisher signaux) {
		this.remboursements = remboursements;
		this.versements = versements;
		this.souscrits = souscrits;
		this.gestion = gestion;
		this.comptes = comptes;
		this.mouvements = mouvements;
		this.alertes = alertes;
		this.evenements = evenements;
		this.configuration = configuration;
		this.dateMetier = dateMetier;
		this.signaux = signaux;
	}

	@KafkaListener(id = "versement-remboursements", topics = "#{@configurationKafka.nomDe('ORDRES_EXECUTES')}",
			groupId = "#{@configurationKafka.groupe('" + MODULE + "')}")
	@Transactional
	@LogMetier(message = "versement remboursé", messageEchec = "remboursement en échec")
	public void recevoir(ConsumerRecord<String, String> message) {
		MessageEvenement evenement = MessageEvenement.lire(message.value());
		if (!REJETE.equals(evenement.type()) || !evenements.premiereFois(configuration.groupe(MODULE), evenement.id())) {
			Activite.sansLigne(); // autre événement que le rejet d'un ordre, ou déjà traité
			return;
		}
		Map<String, Object> contenu = evenement.contenu();
		if (VERSEMENT.equals(contenu.get("type"))) {
			rembourser(UUID.fromString(texte(contenu, "ordreId")), texte(contenu, "numeroContrat"),
					new BigDecimal(texte(contenu, "montant")), texte(contenu, "motif"));
		} else {
			Activite.sansLigne(); // rejet d'un autre type d'ordre : rien à rembourser
		}
	}

	/** Rembourse un ordre de versement rejeté, s'il avait été débité et pas encore remboursé. */
	@Transactional
	public void rembourser(UUID ordreId, String numeroContrat, BigDecimal montant, String motif) {
		Activite.contrat(numeroContrat);
		Activite.montant(montant);
		if (remboursements.existsById(ordreId)) {
			Activite.sansLigne();
			return;
		}
		Optional<VersementLibre> libre = versements.parOrdre(ordreId);
		Optional<Long> compteId;
		String libelle;
		if (libre.isPresent()) {
			compteId = Optional.of(libre.get().getCompteSourceId());
			libelle = "Remboursement versement libre rejeté";
		} else if (souscrits.estDuPremierVersement(numeroContrat, ordreId)) {
			compteId = gestion.titulaire(numeroContrat).flatMap(c -> comptes.findByCustomerId(c).stream().findFirst())
					.map(Compte::getId);
			libelle = "Remboursement versement initial rejeté";
		} else {
			Activite.sansLigne();
			return; // contrat de test : rien n'a été débité
		}
		OffsetDateTime maintenant = dateMetier.maintenant().toOffsetDateTime();
		String motifCourt = motif == null ? null : motif.substring(0, Math.min(motif.length(), MOTIF_LONGUEUR_MAX));
		Optional<Compte> compte = compteId.flatMap(comptes::verrouiller);
		compte.ifPresent(c -> Activite.cliente(c.getCustomerId()));
		long centimes = montant.movePointRight(2).longValueExact();
		if (compte.isEmpty() || !compte.get().isActif() || centimes <= 0) {
			remboursements.save(new Remboursement(ordreId, numeroContrat, montant, motifCourt, Remboursement.ECHEC,
					compteId.orElse(null), maintenant));
			alertes.signaler(ORIGINE_ALERTE, "Remboursement automatique impossible (compte courant absent ou inactif) : "
					+ "contrat " + numeroContrat + ", " + montant.toPlainString() + " €, à rembourser à la main.");
			Activite.refus("remboursement impossible", "COMPTE_INACTIF");
			return;
		}
		compte.get().crediter(centimes, maintenant);
		mouvements.save(Mouvement.remboursementEpargne(compte.get().getId(), centimes, libelle, numeroContrat,
				maintenant));
		signaux.publishEvent(remboursements.save(new Remboursement(ordreId, numeroContrat, montant, motifCourt,
				Remboursement.REMBOURSE, compte.get().getId(), maintenant))); // CU-569 : RepriseVersementsPer
	}

	/** V9 : ordres du contrat déjà remboursés sur le compte courant (suivi du contrat). */
	@Transactional(readOnly = true)
	public Set<UUID> rembourses(String numeroContrat) {
		return remboursements.findByNumeroContrat(numeroContrat).stream().filter(Remboursement::estRembourse)
				.map(Remboursement::getOrdreId).collect(Collectors.toSet());
	}

	private static String texte(Map<String, Object> contenu, String cle) {
		Object valeur = contenu.get(cle);
		if (valeur == null) {
			throw new IllegalArgumentException("ordre rejeté incomplet : " + cle);
		}
		return valeur.toString();
	}

}
