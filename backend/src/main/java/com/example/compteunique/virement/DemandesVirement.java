package com.example.compteunique.virement;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.EvenementSecurite;
import com.example.compteunique.credit.DocumentsImmobiliers.Telechargement;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.messagerie.Messagerie;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.securite.JournalSecurite;
import com.example.compteunique.virement.DemandeVirement.Statut;
import com.example.compteunique.virement.VirementService.Recapitulatif;
import com.example.compteunique.virement.VirementService.Saisie;

/**
 * CU-707 : demandes d'accord du conseiller pour un gros virement. Chaque changement de statut verrouille la demande : la
 * première action gagne, l'autre reçoit un message clair. Un e-mail ne part qu'une fois le changement enregistré, sans
 * montant ni IBAN. Jamais de montant, d'IBAN, de nom, de motif ni de nom de fichier dans les logs.
 */
@Service
@Loggable
public class DemandesVirement {

	static final String PAGE_TEST = "/test/virements-a-valider";
	/** Conseillers fictifs, en attendant l'outil des conseillers. */
	static final List<String> CONSEILLERS = List.of("Conseiller fictif 1", "Conseiller fictif 2");

	static final String INDISPONIBLE = "La demande au conseiller est indisponible pour le moment.";
	static final String INTROUVABLE = "Demande introuvable";
	static final String CLE_INVALIDE = "Demande invalide. Rechargez la page.";
	static final String MOTIF_MANQUANT = "Indiquez le motif de votre virement.";
	static final String MOTIF_TROP_LONG = "Motif trop long : 300 caractères au maximum.";
	static final String PLUS_NECESSAIRE = "Ce virement n'a plus besoin de l'accord de votre conseiller. Continuez pour recevoir "
			+ "votre code.";
	static final String DEJA_REPONDU = "Votre conseiller vient de répondre à cette demande : elle n'a pas été annulée.";
	static final String PLUS_ANNULABLE = "Cette demande ne peut plus être annulée.";
	static final String PLUS_EN_ATTENTE = "Cette demande n'attend plus de réponse : la cliente l'a annulée ou un conseiller a "
			+ "déjà répondu.";
	static final String JUSTIFICATIF_A_OUVRIR = "Ouvrez le justificatif avant de décider.";
	static final String MOTIF_DECISION = "Indiquez le motif de votre décision (300 caractères au maximum).";

	private final CompteService compteService;
	private final CompteRepository comptes;
	private final DossierRepository dossiers;
	private final VirementService virements;
	private final SeuilsVirement seuils;
	private final Stockage stockage;
	private final Suites suites;
	private final int delaiJoursOuvres;
	private final TransactionTemplate transaction;
	private final Clock horloge;

	/** Tables de la demande. */
	@Component
	record Stockage(DemandeVirementRepository demandes, ChangementConseillerRepository changements,
			JustificatifsVirement justificatifs, JustificatifVirementRepository fichiers) {
	}

	/** Messages et journaux. */
	@Component
	record Suites(Messagerie messagerie, JournalSecurite securite, JournalRecette recette) {
	}

	/** Ce que la cliente voit de sa demande : jamais l'IBAN complet ; motifDecision seulement pour un refus. */
	public record Vue(Long id, Statut statut, String nomBeneficiaire, String ibanMasque, long montantCentimes, String libelle,
			String motif, OffsetDateTime creeLe, OffsetDateTime echeance, String motifDecision, OffsetDateTime codesBloquesJusquAu,
			boolean justificatif) {
	}

	@Autowired
	DemandesVirement(CompteService compteService, CompteRepository comptes, DossierRepository dossiers,
			VirementService virements, SeuilsVirement seuils, Stockage stockage, Suites suites,
			@Value("${app.virements.delai-conseiller-jours}") int delaiJoursOuvres, TransactionTemplate transaction) {
		this(compteService, comptes, dossiers, virements, seuils, stockage, suites, delaiJoursOuvres, transaction,
				Clock.systemDefaultZone());
	}

	DemandesVirement(CompteService compteService, CompteRepository comptes, DossierRepository dossiers,
			VirementService virements, SeuilsVirement seuils, Stockage stockage, Suites suites, int delaiJoursOuvres,
			TransactionTemplate transaction, Clock horloge) {
		this.compteService = compteService;
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.virements = virements;
		this.seuils = seuils;
		this.stockage = stockage;
		this.suites = suites;
		this.delaiJoursOuvres = delaiJoursOuvres;
		this.transaction = transaction;
		this.horloge = horloge;
	}

	public boolean depotPossible() {
		return stockage.justificatifs().disponible();
	}

	public boolean environnementTest() {
		return stockage.justificatifs().environnementTest();
	}

	/** Le virement est enregistré « bloqué » avec son justificatif. cle : le même envoi reçu deux fois ne crée qu'une demande. */
	@LogMetier(message = "virement bloqué en attente du conseiller", messageEchec = "demande au conseiller refusée")
	public Vue creer(String jetonSession, String cle, Long beneficiaireId, String montant, String libelle, String motif,
			List<MultipartFile> fichier) {
		exigerActif();
		Compte compte = compteService.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		UUID numero = lireCle(cle);
		Optional<DemandeVirement> dejaRecue = stockage.demandes().findByCustomerIdAndCle(compte.getCustomerId(), numero);
		if (dejaRecue.isPresent()) {
			Activite.sansLigne();
			return vue(dejaRecue.get());
		}
		String motifRetenu = motif == null ? "" : motif.strip();
		if (motifRetenu.isEmpty() || motifRetenu.length() > DemandeVirement.MOTIF_MAX) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, motifRetenu.isEmpty() ? MOTIF_MANQUANT : MOTIF_TROP_LONG);
		}
		// Contrôlé avant le fichier, long à vérifier, puis de nouveau au moment d'enregistrer.
		OffsetDateTime recueLe = maintenant();
		atteint(virements.controler(jetonSession, beneficiaireId, montant, libelle, recueLe), recueLe);
		Chiffre chiffre = stockage.justificatifs().preparer(compte.getCustomerId(), numero, fichier);
		return transaction.execute(t -> {
			// Un double clic attend ici la fin du premier envoi, puis retrouve sa demande.
			comptes.verrouiller(compte.getId()).orElseThrow(CompteInaccessibleException::new);
			Optional<DemandeVirement> premierEnvoi = stockage.demandes().findByCustomerIdAndCle(compte.getCustomerId(), numero);
			if (premierEnvoi.isPresent()) {
				Activite.sansLigne();
				return vue(premierEnvoi.get());
			}
			OffsetDateTime maintenant = maintenant();
			Saisie saisie = virements.controler(jetonSession, beneficiaireId, montant, libelle, maintenant);
			DemandeVirement demande = stockage.demandes().saveAndFlush(new DemandeVirement(numero, saisie, motifRetenu,
					atteint(saisie, maintenant), CONSEILLERS.get(0), JoursOuvresConseiller.ajouter(maintenant, delaiJoursOuvres),
					maintenant));
			stockage.justificatifs().enregistrer(demande, chiffre, maintenant);
			return vue(demande, true);
		});
	}

	public List<Vue> lister(String jetonSession) {
		if (!seuils.actif()) {
			return List.of();
		}
		List<DemandeVirement> demandes = stockage.demandes()
				.findByCustomerIdOrderByIdDesc(compteService.compteCourant(jetonSession).getCustomerId());
		Set<Long> avecFichier = stockage.fichiers().presents(demandes.stream().map(DemandeVirement::getId).toList());
		return demandes.stream().map(d -> vue(d, avecFichier.contains(d.getId()))).toList();
	}

	/** statutVu : celui affiché à la cliente ; si le conseiller a répondu entre-temps, rien n'est annulé. */
	@LogMetier(message = "demande de virement annulée", messageEchec = "annulation de la demande de virement refusée")
	public Vue annuler(String jetonSession, Long id, Statut statutVu) {
		exigerMienne(jetonSession, id);
		return transaction.execute(t -> {
			DemandeVirement demande = verrouiller(id);
			if (demande.getStatut() != Statut.BLOQUE && demande.getStatut() != Statut.AUTORISE) {
				throw new DemandeRefusee(HttpStatus.CONFLICT,
						demande.getStatut() == Statut.REFUSE ? DEJA_REPONDU : PLUS_ANNULABLE);
			}
			if (demande.getStatut() != statutVu) {
				throw new DemandeRefusee(HttpStatus.CONFLICT, DEJA_REPONDU);
			}
			demande.annuler(maintenant());
			virements.annulerEnAttente(demande);
			stockage.justificatifs().effacer(demande);
			return vue(demande, false);
		});
	}

	/** Virement autorisé : code SMS, puis signature habituelle (POST /virements/{id}/signature). */
	public Recapitulatif envoyerCode(String jetonSession, Long id) {
		exigerActif();
		Compte compte = exigerMienne(jetonSession, id);
		return transaction.execute(t -> virements.preparerAutorise(compte, verrouiller(id)));
	}

	public Telechargement justificatif(String jetonSession, Long id) {
		exigerMienne(jetonSession, id);
		return stockage.justificatifs().lire(stockage.demandes().findById(id).orElseThrow(DemandesVirement::introuvable));
	}

	// --- Conseiller : appelé seulement par la page de recette (OutilsVirementsController) et la tâche des retards.

	List<DemandeVirement> enAttente() {
		return stockage.demandes().findByStatutOrderById(Statut.BLOQUE);
	}

	List<DemandeVirement> decidees() {
		return stockage.demandes().findTop100ByStatutNotOrderByIdDesc(Statut.BLOQUE);
	}

	/** Note l'ouverture par le conseiller chargé : il ne peut pas décider avant. */
	public Telechargement ouvrirJustificatif(Long id) {
		return transaction.execute(t -> {
			DemandeVirement demande = bloquee(id);
			Telechargement fichier = stockage.justificatifs().lire(demande);
			demande.justificatifOuvert(maintenant());
			return fichier;
		});
	}

	@LogMetier(message = "virement autorisé par le conseiller", messageEchec = "décision du conseiller impossible")
	public void decider(Long id, boolean accord, String motif) {
		String motifRetenu = motif == null ? "" : motif.strip();
		if (motifRetenu.isEmpty() || motifRetenu.length() > DemandeVirement.MOTIF_MAX) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MOTIF_DECISION);
		}
		DemandeVirement decidee = transaction.execute(t -> {
			DemandeVirement demande = bloquee(id);
			if (demande.getJustificatifOuvertLe() == null) {
				throw new DemandeRefusee(HttpStatus.CONFLICT, JUSTIFICATIF_A_OUVRIR);
			}
			demande.decider(accord, motifRetenu, maintenant());
			suites.recette().enregistrer(PAGE_TEST, "Demande de virement " + id, Statut.BLOQUE,
					demande.getStatut() + ", " + demande.getDecidePar());
			return demande;
		});
		Activite.cliente(decidee.getCustomerId());
		if (accord) {
			prevenir(decidee, "Votre virement est autorisé", "Votre conseiller a autorisé votre virement. Connectez-vous à votre "
					+ "espace, page « Faire un virement », pour le signer. Rien n'a encore été débité.");
		} else {
			Activite.resultat("virement refusé par le conseiller");
			prevenir(decidee, "Votre virement est refusé", "Votre conseiller a refusé votre virement. Connectez-vous à votre "
					+ "espace, page « Faire un virement », pour lire le motif. Rien n'a été débité.");
		}
	}

	/** Demandes sans réponse à la date limite, une transaction par demande. */
	void traiterRetards() {
		for (Long id : stockage.demandes().enRetard(maintenant())) {
			changerDeConseiller(id, false);
		}
	}

	/** Recette : même traitement qu'un vrai retard, sans attendre la date limite. */
	public void simulerRetard(Long id) {
		if (!changerDeConseiller(id, true)) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, PLUS_EN_ATTENTE);
		}
	}

	/**
	 * La demande est relue une fois verrouillée : un autre serveur a pu la traiter (nouvelle date limite), la cliente
	 * l'annuler ou le conseiller répondre. Un seul changement, donc un seul e-mail.
	 */
	private boolean changerDeConseiller(Long id, boolean simule) {
		DemandeVirement confiee = transaction.execute(t -> {
			OffsetDateTime maintenant = maintenant();
			DemandeVirement demande = verrouiller(id);
			if (demande.getStatut() != Statut.BLOQUE || !simule && demande.getEcheance().isAfter(maintenant)) {
				return null;
			}
			String ancien = demande.getConseiller();
			String nouveau = CONSEILLERS.get((CONSEILLERS.indexOf(ancien) + 1) % CONSEILLERS.size());
			demande.confierA(nouveau, JoursOuvresConseiller.ajouter(maintenant, delaiJoursOuvres));
			stockage.changements().save(new ChangementConseiller(id, ancien, nouveau, maintenant));
			if (simule) {
				suites.recette().enregistrer(PAGE_TEST, "Demande de virement " + id + " : délai dépassé", ancien, nouveau);
			}
			Activite.changement("DemandesVirement.traiterRetards", "demande de virement confiée à un autre conseiller",
					demande.getCustomerId());
			return demande;
		});
		if (confiee != null) {
			prevenir(confiee, "Votre demande de virement prend plus de temps", "Votre conseiller n'a pas encore répondu à votre "
					+ "demande de virement. Elle est confiée à un autre conseiller. Votre virement reste bloqué et rien n'a été débité.");
		}
		return confiee != null;
	}

	private void prevenir(DemandeVirement demande, String objet, String texte) {
		Compte compte = compteService.compteDe(demande.getCustomerId());
		dossiers.findById(compte.getDossierId()).map(d -> d.getEmail())
				.ifPresent(email -> suites.messagerie().envoyerEmail(email, objet, texte));
	}

	/** Seuil plus atteint (minuit est passé) : la cliente continue sans justificatif. */
	private SeuilAtteint atteint(Saisie saisie, OffsetDateTime maintenant) {
		return seuils.atteint(saisie.compte().getId(), saisie.centimes(), maintenant, HttpStatus.UNPROCESSABLE_CONTENT, false)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, PLUS_NECESSAIRE, true));
	}

	private void exigerActif() {
		if (!seuils.actif()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE, true);
		}
	}

	/** Demande d'une autre cliente : même réponse qu'une demande inconnue, avec une trace dans le journal de sécurité. */
	private Compte exigerMienne(String jetonSession, Long id) {
		Compte compte = compteService.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		if (!stockage.demandes().existsByIdAndCustomerId(id, compte.getCustomerId())) {
			if (stockage.demandes().existsById(id)) {
				suites.securite().enregistrer(EvenementSecurite.documentRefuse(compte.getCustomerId(), maintenant()));
			}
			throw introuvable();
		}
		return compte;
	}

	private DemandeVirement verrouiller(Long id) {
		return stockage.demandes().verrouiller(id).orElseThrow(DemandesVirement::introuvable);
	}

	private DemandeVirement bloquee(Long id) {
		DemandeVirement demande = verrouiller(id);
		if (demande.getStatut() != Statut.BLOQUE) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, PLUS_EN_ATTENTE);
		}
		return demande;
	}

	private static DemandeRefusee introuvable() {
		return new DemandeRefusee(HttpStatus.NOT_FOUND, INTROUVABLE);
	}

	private static UUID lireCle(String cle) {
		try {
			return UUID.fromString(cle == null ? "" : cle);
		} catch (IllegalArgumentException invalide) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CLE_INVALIDE);
		}
	}

	private Vue vue(DemandeVirement d) {
		return vue(d, !stockage.fichiers().presents(List.of(d.getId())).isEmpty());
	}

	private Vue vue(DemandeVirement d, boolean justificatif) {
		return new Vue(d.getId(), d.getStatut(), d.getNomBeneficiaire(), IbanBeneficiaire.masquer(d.getIbanBeneficiaire()),
				d.getMontantCentimes(), d.getLibelle(), d.getMotif(), d.getCreeLe(), d.getEcheance(),
				d.getStatut() == Statut.REFUSE ? d.getMotifDecision() : null,
				d.codesBloques(maintenant()) ? d.getCodesBloquesJusquAu() : null, justificatif);
	}

	private OffsetDateTime maintenant() {
		return OffsetDateTime.now(horloge);
	}

}
