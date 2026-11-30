package com.example.compteunique.compte;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.example.compteunique.connexion.ConnexionService;
import com.example.compteunique.logging.Loggable;

// CU-20 (US-15) : une cliente n'accède qu'aux comptes rattachés à son customer_id.
// Pas de @Transactional sur consulter : l'exception de refus annulerait l'écriture au journal.
@Service
@Loggable
public class CompteService {

	/** Pages de test : aucun compte pour l'identifiant saisi. */
	public static final String CLIENTE_INCONNUE = "Aucune cliente avec un compte courant pour cet identifiant.";

	private final ConnexionService connexion;
	private final CompteRepository comptes;
	private final JournalSecuriteRepository journal;
	private final MouvementRepository mouvements;

	public CompteService(ConnexionService connexion, CompteRepository comptes, JournalSecuriteRepository journal,
			MouvementRepository mouvements) {
		this.connexion = connexion;
		this.comptes = comptes;
		this.journal = journal;
		this.mouvements = mouvements;
	}

	/** CU-11 : derniers mouvements d'un compte déjà contrôlé par {@link #consulter}. */
	public List<Mouvement> mouvements(Compte compte) {
		return mouvements.findTop50ByCompteIdOrderByEffectueLeDescIdDesc(compte.getId());
	}

	/**
	 * CU-146 et CU-147 : compte courant de la cliente connectée (celui rattaché à son identifiant de connexion) ;
	 * refus « compte inaccessible » si elle n'en a pas.
	 */
	public Compte compteCourant(String jetonSession) {
		return comptes.findByIdentifiantConnexionId(cliente(jetonSession))
				.orElseThrow(CompteInaccessibleException::new);
	}

	/**
	 * CU-147 : identifiant du compte courant de la cliente connectée, sans charger le compte : la signature d'un
	 * virement le relit ensuite verrouillé, avec son solde à jour.
	 */
	public Long compteCourantId(String jetonSession) {
		return comptes.idParIdentifiantConnexion(cliente(jetonSession))
				.orElseThrow(CompteInaccessibleException::new);
	}

	/** Outils de recette : compte courant de la cliente dont l'identifiant est saisi sur une page de test. */
	public Compte compteParIdentifiant(String identifiant) {
		return connexion.idParIdentifiant(identifiant).flatMap(comptes::findByIdentifiantConnexionId)
				.orElseThrow(CompteInaccessibleException::new);
	}

	/** CU-10 : compte courant d'une cliente (dossier, identifiant), pour le contrôle gel des avoirs et PPE. */
	public Compte compteDe(UUID customerId) {
		return comptes.findByCustomerId(customerId).stream().filter(c -> c.getIdentifiantConnexionId() != null)
				.findFirst().orElseThrow(CompteInaccessibleException::new);
	}

	/** Outils de recette : identifiant masqué de la cliente. */
	public String identifiantMasque(UUID customerId) {
		return comptes.findByCustomerId(customerId).stream().map(Compte::getIdentifiantConnexionId)
				.filter(java.util.Objects::nonNull).findFirst().map(connexion::identifiantMasque).orElse("inconnue");
	}

	public List<Compte> mesComptes(String jetonSession) {
		return customerId(cliente(jetonSession)).map(comptes::findByCustomerId).orElseGet(List::of);
	}

	public Compte consulter(String jetonSession, String compteDemande) {
		Long cliente = cliente(jetonSession);
		Optional<UUID> customerId = customerId(cliente);
		return customerId
				.flatMap(titulaire -> numero(compteDemande).flatMap(id -> comptes.findByIdAndCustomerId(id, titulaire)))
				.orElseThrow(() -> {
					journal.save(new EvenementSecurite(cliente, customerId.orElse(null), compteDemande,
							OffsetDateTime.now()));
					return new CompteInaccessibleException();
				});
	}

	private Long cliente(String jetonSession) {
		return connexion.idDeLaSession(jetonSession).orElseThrow(ClienteNonConnecteeException::new);
	}

	private Optional<UUID> customerId(Long cliente) {
		return comptes.findByIdentifiantConnexionId(cliente).map(Compte::getCustomerId);
	}

	// Un identifiant qui n'est pas un nombre est traité comme un compte inexistant.
	private static Optional<Long> numero(String compteDemande) {
		return compteDemande.matches("\\d{1,18}") ? Optional.of(Long.valueOf(compteDemande)) : Optional.empty();
	}

}
