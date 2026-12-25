package com.example.compteunique.conformite;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.Controle.Operation;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ServiceSanctions.Identite;
import com.example.compteunique.conformite.ServiceSanctions.Resultat;
import com.example.compteunique.conformite.ServiceSanctions.SansReponse;
import com.example.compteunique.logging.Loggable;

/**
 * CU-10 : contrôle gel des avoirs et PPE, refait à chaque souscription d'un PER ou d'une assurance vie (PER-04, AV-01) et
 * avant une proposition de supports (CU-348). Un contrôle ne sert qu'à une seule demande. L'appel du service se fait
 * hors transaction (jusqu'à 4 essais de 5 secondes : 1 envoi et 3 relances).
 */
@Service
@Loggable
public class ControleConformite {

	/** CU-10, texte exact. */
	public static final String EN_COURS_DE_VALIDATION = "Votre demande est en cours de validation. Vous serez informée de la décision.";
	// Mêmes messages que CU-28 ; en cas de gel des avoirs, la raison n'est pas donnée.
	public static final String NE_PEUT_PAS_ABOUTIR = "Votre demande ne peut pas aboutir en ligne. Un conseiller reviendra vers vous.";
	public static final String SANS_RESULTAT = "La vérification de votre identité n'a pas pu aboutir pour le moment. Votre demande est en attente et un conseiller a été alerté.";
	public static final String REFUSEE = "Votre demande n'a pas été acceptée.";

	/** 1 envoi + 3 relances automatiques au plus. */
	static final int ESSAIS_MAX = 4;

	/** Suite d'un contrôle ; message vide : la demande continue. */
	public record Verdict(Statut statut, String message) {

		static Verdict de(Statut statut) {
			return new Verdict(statut, messageDe(statut));
		}

		public boolean poursuivre() {
			return statut == Statut.VALIDE || statut == Statut.ACCORDE;
		}

	}

	private static final Logger log = LoggerFactory.getLogger(ControleConformite.class);

	private final ServiceSanctions service;
	private final RegistreControles registre;

	public ControleConformite(ServiceSanctions service, RegistreControles registre) {
		this.service = service;
		this.registre = registre;
	}

	/**
	 * À la validation d'une souscription, avant l'envoi du code de signature. Une demande en attente, bloquée, refusée ou
	 * déjà accordée par un responsable garde son résultat ; sinon le contrôle est refait.
	 */
	public Verdict controlerSouscription(UUID cliente, Produit produit, Long souscriptionId) {
		return registre.dernierDeSouscription(souscriptionId).filter(s -> s != Statut.VALIDE && s != Statut.CLOS)
				.map(Verdict::de).orElseGet(() -> controler(cliente, Operation.SOUSCRIPTION, produit, souscriptionId));
	}

	/**
	 * CU-348 : avant une proposition de supports. Une demande PPE en attente, bloquée ou accordée garde son résultat ;
	 * sinon le contrôle est refait pour cette proposition.
	 */
	public Verdict controlerProposition(UUID cliente, Produit produit) {
		return controlerProposition(cliente, produit, null);
	}

	/**
	 * CU-705 : même contrôle, propre à une souscription : l'accord d'un ancien contrat ou d'un arbitrage ne sert pas, et
	 * celui-ci ne sert qu'à elle. souscriptionId vide : contrôle du produit, sans souscription.
	 */
	public Verdict controlerProposition(UUID cliente, Produit produit, Long souscriptionId) {
		return registre.derniereProposition(cliente, produit, souscriptionId)
				.filter(s -> s == Statut.ATTENTE_RESPONSABLE || s == Statut.BLOQUE || s == Statut.ACCORDE)
				.map(Verdict::de).orElseGet(() -> controler(cliente, Operation.PROPOSITION, produit, souscriptionId));
	}

	/**
	 * CU-528 : résultat du dernier contrôle des supports, sans interroger le service (relu à l'envoi du code et à la
	 * signature d'une souscription avec des unités de compte) ; vide sans contrôle.
	 */
	public Optional<Verdict> etatProposition(UUID cliente, Produit produit, Long souscriptionId) {
		return registre.derniereProposition(cliente, produit, souscriptionId).map(Verdict::de);
	}

	/**
	 * AV-11 (CU-340, PO 22/12/2026) : gel des avoirs, avant le code de signature d'un rachat puis avant chaque virement.
	 * Un blocage reste tant que l'équipe ne l'a pas clos. Une cliente PPE continue : aucune demande à un responsable, et
	 * l'accord déjà donné pour les supports ou l'arbitrage n'est ni lu ni changé.
	 */
	public Verdict controlerRachat(UUID cliente, Produit produit) {
		if (registre.rachatBloque(cliente, produit)) {
			return Verdict.de(Statut.BLOQUE);
		}
		Identite identite = registre.identite(cliente);
		for (int essai = 1; essai <= ESSAIS_MAX; essai++) {
			try {
				Statut statut = service.interroger(identite) == Resultat.CORRESPONDANCE_SANCTIONS ? Statut.BLOQUE
						: Statut.VALIDE;
				registre.enregistrerRachat(cliente, produit, statut, essai);
				return Verdict.de(statut);
			} catch (SansReponse absence) {
				tracerSansReponse(essai);
			}
		}
		registre.enregistrerRachat(cliente, produit, Statut.EN_ATTENTE, ESSAIS_MAX);
		return Verdict.de(Statut.EN_ATTENTE);
	}

	/** Suite donnée à la souscription en cours (écran) ; vide tant qu'aucun contrôle ne l'arrête. */
	public Optional<Verdict> etatSouscription(Long souscriptionId) {
		return registre.dernierDeSouscription(souscriptionId).filter(s -> s != Statut.CLOS).map(Verdict::de);
	}

	/** Nouvelle saisie du versement : refusée pendant une attente ou un blocage ; un ancien contrôle ne sert plus. */
	public void nouvelleSaisie(Long souscriptionId) {
		refuserPendantAttente(souscriptionId);
		registre.clore(souscriptionId);
	}

	/** Demande en attente ou bloquée : aucune modification ; une demande refusée par un responsable peut être refaite. */
	public void refuserPendantAttente(Long souscriptionId) {
		etatSouscription(souscriptionId).filter(v -> v.message() != null && v.statut() != Statut.REFUSE).ifPresent(v -> {
			throw new DemandeRefusee(HttpStatus.CONFLICT, v.message());
		});
	}

	/** Signature : vrai si le contrôle de cette souscription est valide ; il ne sert alors plus à une autre. */
	public boolean utiliser(Long souscriptionId) {
		return registre.utiliser(souscriptionId);
	}

	private Verdict controler(UUID cliente, Operation operation, Produit produit, Long souscriptionId) {
		Identite identite = registre.identite(cliente);
		for (int essai = 1; essai <= ESSAIS_MAX; essai++) {
			try {
				Statut statut = statut(service.interroger(identite));
				return Verdict.de(registre.enregistrer(cliente, operation, produit, souscriptionId, statut, essai));
			} catch (SansReponse absence) {
				tracerSansReponse(essai);
			}
		}
		return Verdict.de(
				registre.enregistrer(cliente, operation, produit, souscriptionId, Statut.EN_ATTENTE, ESSAIS_MAX));
	}

	/** Avant une relance automatique. */
	private static void tracerSansReponse(int essai) {
		MDC.put("layer", "service");
		try {
			log.warn("service de controle gel des avoirs / PPE sans reponse, essai {}", essai);
		} finally {
			MDC.remove("layer");
		}
	}

	private static Statut statut(Resultat resultat) {
		return switch (resultat) {
			case AUCUNE_CORRESPONDANCE -> Statut.VALIDE;
			case CORRESPONDANCE_PEP -> Statut.ATTENTE_RESPONSABLE;
			case CORRESPONDANCE_SANCTIONS -> Statut.BLOQUE;
		};
	}

	static String messageDe(Statut statut) {
		return switch (statut) {
			case ATTENTE_RESPONSABLE -> EN_COURS_DE_VALIDATION;
			case BLOQUE -> NE_PEUT_PAS_ABOUTIR;
			case EN_ATTENTE -> SANS_RESULTAT;
			case REFUSE -> REFUSEE;
			case VALIDE, ACCORDE, CLOS -> null;
		};
	}

}
