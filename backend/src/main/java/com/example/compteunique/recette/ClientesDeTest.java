package com.example.compteunique.recette;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.activation.ActivationService;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.connexion.IdentifiantConnexionService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Categories.PaysNaissance;
import com.example.compteunique.dossier.Categories.ResultatControle;
import com.example.compteunique.dossier.Categories.TypePiece;
import com.example.compteunique.dossier.ControlesRequete;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.dossier.DossierService;
import com.example.compteunique.dossier.IdentiteRequete;
import com.example.compteunique.dossier.ReglesIdentite;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ouverture.CreationCompte;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.virement.ReceptionVirement;
import com.example.compteunique.virement.VirementEntrant;

/**
 * Outil de recette (PO, 30/11/2026) : cliente de test prête à souscrire. Identité « Test Conforme », compte courant
 * ouvert et activé, virement entrant simulé de 5 000 €, profil investisseur validé, aucun contrat. Passe par les services
 * de l'application, dans une seule transaction : un refus (mot de passe) n'enregistre rien. Le mot de passe est choisi par
 * la testeuse, contrôlé et haché comme à l'activation, jamais affiché ni écrit. Refusé en preprod et prod.
 */
@Service
@Loggable
public class ClientesDeTest {

	static final long VERSEMENT_CENTIMES = 500_000;
	static final int AGE_MIN = 30;
	static final int AGES = 25;
	private static final int JOURS = 365;
	private static final int DEPART_RETRAITE = 20;
	private static final int PIECES = 1_000_000_000;
	private static final long PLAFOND_RETRAITE = 5_000;
	private static final int TMI = 30;

	/** Réaction à la baisse qui donne chaque profil (règle de CU-10). */
	private static final Map<String, String> REACTIONS = Map.of("PRUDENT", "RETIRER", "EQUILIBRE", "ATTENDRE",
			"DYNAMIQUE", "INVESTIR");

	private final SecureRandom alea = new SecureRandom();
	private final DossierService dossierService;
	private final DossierRepository dossiers;
	private final CreationCompte creation;
	private final IdentifiantConnexionService identifiants;
	private final ActivationService activation;
	private final ReceptionVirement reception;
	private final ProfilClientService profils;
	private final CompteService comptes;
	private final JournalRecette journal;
	private final DateMetier dateMetier;
	private final boolean actif;

	@SuppressWarnings("java:S107") // un outil qui appelle les services de plusieurs modules (ADR-001)
	public ClientesDeTest(DossierService dossierService, DossierRepository dossiers, CreationCompte creation,
			IdentifiantConnexionService identifiants, ActivationService activation, ReceptionVirement reception,
			ProfilClientService profils, CompteService comptes, JournalRecette journal, DateMetier dateMetier,
			@Value("${app.fonctionnalites.outils-test:false}") boolean actif) {
		this.dossierService = dossierService;
		this.dossiers = dossiers;
		this.creation = creation;
		this.identifiants = identifiants;
		this.activation = activation;
		this.reception = reception;
		this.profils = profils;
		this.comptes = comptes;
		this.journal = journal;
		this.dateMetier = dateMetier;
		this.actif = actif;
	}

	/** Cliente créée : identifiant de connexion et profil. */
	public record ClienteDeTest(String identifiant, String profil, long soldeCentimes) {
	}

	/** naissance : facultative (CU-619), tirée au hasard si elle est vide ; jamais journalisée. */
	@Transactional
	public ClienteDeTest creer(String profil, String motDePasse, String confirmation, LocalDate naissance) {
		if (!actif) {
			throw new OutilIndisponible();
		}
		String reaction = REACTIONS.get(profil == null ? "" : profil);
		if (reaction == null) {
			throw new ProfilInconnu();
		}
		if (naissance != null) {
			String erreur = ReglesIdentite.erreurNaissance(naissance, LocalDate.now());
			if (erreur != null) {
				throw new NaissanceRefusee(erreur);
			}
		}
		Dossier dossier = dossierSigne(naissance);
		Compte compte = creation.ouvrir(dossier);
		Long identifiantId = compte.getIdentifiantConnexionId();
		identifiants.definirMotDePasse(identifiantId, motDePasse, confirmation, activation.interdits(identifiantId));
		reception.recevoir(new VirementEntrant(compte.getIban(), VERSEMENT_CENTIMES, "Outils de recette",
				"Virement de test", true));
		int annee = dateMetier.aujourdhui().getYear();
		profils.valider(compte.getCustomerId(), new Reponses("CELIBATAIRE", "SALARIE", "DE_10K_A_100K", "LIVRETS",
				"RETRAITE", "PLUS_8_ANS", reaction, "DE_10_A_30", "AUCUNE", PLAFOND_RETRAITE, annee, TMI,
				annee + DEPART_RETRAITE), true);
		journal.enregistrer("/test/clientes", "Cliente de test " + comptes.identifiantMasque(compte.getCustomerId()), null,
				"créée, profil " + profil + ", " + VERSEMENT_CENTIMES + " centimes");
		return new ClienteDeTest(identifiants.identifiantDe(identifiantId).orElseThrow(), profil, VERSEMENT_CENTIMES);
	}

	/**
	 * Date de naissance et numéro de pièce tirés au hasard : le contrôle de doublon (CU-9) ne bloque ni la cliente de test
	 * suivante, ni une ouverture de compte « Test Conforme » faite à l'écran. Date choisie : c'est la commune, fictive, qui change.
	 */
	private Dossier dossierSigne(LocalDate choisie) {
		String reference = "cliente-test-" + UUID.randomUUID();
		LocalDate naissance = choisie != null ? choisie
				: LocalDate.now().minusYears(AGE_MIN + (long) alea.nextInt(AGES)).minusDays(alea.nextInt(JOURS));
		String commune = choisie == null ? "Paris" : "Testville " + alea.nextInt(PIECES);
		dossierService.renseignerIdentite(reference, new IdentiteRequete("Mme", "Conforme", null, "Test", naissance, commune,
				PaysNaissance.FRANCE, Nationalite.FRANCE, "1 rue de Test", null, "75001", "Paris", "France",
				reference + "@example.test", "0600000000", null, TypePiece.CARTE_NATIONALE_IDENTITE,
				String.format("TEST%09d", alea.nextInt(PIECES)), LocalDate.now().plusYears(AGE_MIN)));
		dossierService.enregistrerControles(reference, new ControlesRequete(ResultatControle.OK, ResultatControle.OK));
		Dossier dossier = dossiers.findByReference(reference).orElseThrow();
		dossier.conventionSignee(OffsetDateTime.now());
		return dossiers.save(dossier);
	}

	/** Outil demandé en preprod ou en prod. */
	public static class OutilIndisponible extends RuntimeException {

		private static final long serialVersionUID = 1L;

		OutilIndisponible() {
			super("Les clientes de test ne sont pas disponibles dans cet environnement.");
		}

	}

	/** Date de naissance future, trop ancienne ou d'une mineure. */
	public static class NaissanceRefusee extends RuntimeException {

		private static final long serialVersionUID = 1L;

		NaissanceRefusee(String message) {
			super(message);
		}

	}

	/** Profil absent ou inconnu. */
	public static class ProfilInconnu extends RuntimeException {

		private static final long serialVersionUID = 1L;

		ProfilInconnu() {
			super("Choisissez un profil : prudent, équilibré ou dynamique.");
		}

	}

}
