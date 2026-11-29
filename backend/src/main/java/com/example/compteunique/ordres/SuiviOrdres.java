package com.example.compteunique.ordres;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService.OrdreIntrouvable;

/**
 * CU-377 (TECH-09) : fonctions publiques du module Ordres pour l'exécution quotidienne (ADR-001, règle 1). Le module
 * Exécution ne lit ni n'écrit jamais la table des ordres : il demande les ordres à exécuter et rend leur résultat.
 * Toujours dans la transaction de l'exécution.
 */
@Service
@Loggable
@Transactional(propagation = Propagation.MANDATORY)
public class SuiviOrdres {

	/** Un ordre à exécuter. Montant vide pour un ordre en parts ; vente remplie si un arbitrage est déjà vendu. */
	public record OrdreAExecuter(UUID id, String numeroContrat, TypeOrdre type, String supportDepart,
			String supportArrivee, BigDecimal montant, BigDecimal nombreParts, LocalDate dateExecutionPrevue,
			BigDecimal montantVente, LocalDate dateVlVente) {

		static OrdreAExecuter de(Ordre o) {
			return new OrdreAExecuter(o.getId(), o.getNumeroContrat(), o.getType(), o.getSupportDepart(),
					o.getSupportArrivee(), o.getMontant(), o.getNombreParts(), o.getDateExecutionPrevue(),
					o.getMontantVente(), o.getDateVlVente());
		}

		/** Vrai si la vente de l'arbitrage est exécutée : il reste l'achat. */
		public boolean vendu() {
			return montantVente != null;
		}

	}

	private final OrdreRepository ordres;
	private final DateMetier dateMetier;
	private final LocalTime heureLimite;

	@Autowired
	public SuiviOrdres(OrdreRepository ordres, DateMetier dateMetier,
			@Value("${app.ordres.heure-limite:12:00}") LocalTime heureLimite) {
		this.ordres = ordres;
		this.dateMetier = dateMetier;
		this.heureLimite = heureLimite;
	}

	/**
	 * Ordres « demandé » ou « en cours » dont l'heure limite du jour d'exécution prévu est passée (ADR-001, section 4 :
	 * les ordres du jour sont figés à l'heure limite), du plus ancien au plus récent, verrouillés.
	 */
	public List<OrdreAExecuter> aExecuter() {
		ZonedDateTime maintenant = dateMetier.maintenant();
		return ordres.aExecuter(StatutOrdre.EN_COURS_D_EXECUTION, maintenant.toLocalDate()).stream()
				.filter(o -> !maintenant.isBefore(o.getDateExecutionPrevue().atTime(heureLimite).atZone(DateMetier.PARIS)))
				.map(OrdreAExecuter::de)
				.toList();
	}

	/** Pas encore de valeur liquidative : l'ordre attend la suivante, son montant reste bloqué. */
	public void mettreEnCours(UUID id) {
		ordre(id).mettreEnCours();
	}

	/** Vente d'un arbitrage exécutée : son support de départ n'est plus bloqué, l'achat suivra. */
	public void vendu(UUID id, BigDecimal montant, LocalDate dateVl) {
		ordre(id).vendu(montant, dateVl);
	}

	/** Ordre exécuté : le montant et les parts réels remplacent l'estimation. */
	public void executer(UUID id, BigDecimal montant, BigDecimal parts) {
		ordre(id).executer(montant, parts, maintenant());
	}

	/** Ordre rejeté : son montant redevient disponible. */
	public void rejeter(UUID id, String motif) {
		ordre(id).rejeter(motif);
	}

	private Ordre ordre(UUID id) {
		return ordres.findById(id).orElseThrow(OrdreIntrouvable::new);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
