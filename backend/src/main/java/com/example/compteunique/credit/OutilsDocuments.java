package com.example.compteunique.credit;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.DocumentImmobilier.Etat;
import com.example.compteunique.credit.DocumentImmobilier.Raison;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.messagerie.Messagerie;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-619 : page /test/documents-pret-immobilier, qui simule la décision de la banque sur un justificatif déposé, en attendant
 * un écran pour les conseillers. Ni nom ni contenu de fichier. Absent en preprod et prod.
 */
@Service
@Loggable
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class OutilsDocuments {

	static final String OBJET = "Un document est à remplacer dans votre espace";
	static final String TEXTE = "Bonjour,\n\nUn document est à remplacer dans votre espace. Connectez-vous à votre espace pour le voir.";
	static final String INTROUVABLE = "Document introuvable pour cette cliente.";
	static final String PAS_RECU = "Seul un document « Reçu » peut être accepté ou à remplacer.";
	static final String RAISON = "Choisissez une raison.";

	private final DossierImmobilierRepository dossiers;
	private final DocumentImmobilierRepository documents;
	private final CompteService comptes;
	private final DossierRepository ouvertures;
	private final Messagerie messagerie;
	private final JournalRecette journal;
	private final DateMetier dateMetier;

	public OutilsDocuments(DossierImmobilierRepository dossiers, DocumentImmobilierRepository documents,
			CompteService comptes, DossierRepository ouvertures, Messagerie messagerie, JournalRecette journal,
			DateMetier dateMetier) {
		this.dossiers = dossiers;
		this.documents = documents;
		this.comptes = comptes;
		this.ouvertures = ouvertures;
		this.messagerie = messagerie;
		this.journal = journal;
		this.dateMetier = dateMetier;
	}

	public record DocumentTest(Long id, String type, Etat etat, Raison raison, OffsetDateTime le) {
	}

	public record DossierTest(Long id, List<DocumentTest> documents) {
	}

	/** Documents déposés, par dossier. */
	@Transactional(readOnly = true)
	public List<DossierTest> lister(String identifiant) {
		return vue(comptes.compteParIdentifiant(identifiant));
	}

	/** accepte à false : « À remplacer », avec une raison obligatoire et un e-mail à la cliente. */
	@Transactional
	public List<DossierTest> decider(String identifiant, long documentId, boolean accepte, Raison raison) {
		if (!accepte && raison == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, RAISON);
		}
		Compte compte = comptes.compteParIdentifiant(identifiant);
		Long dossierId = documents.dossierDuDocument(documentId).orElseThrow(OutilsDocuments::introuvable);
		// Le dossier est verrouillé avant de lire l'état : un dépôt de la cliente au même moment attend, ou passe avant.
		dossiers.verrouiller(dossierId, compte.getCustomerId()).orElseThrow(OutilsDocuments::introuvable);
		DocumentImmobilier document = documents.findById(documentId).filter(OutilsDocuments::justificatif)
				.orElseThrow(OutilsDocuments::introuvable);
		if (document.getEtat() != Etat.RECU) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, PAS_RECU);
		}
		Raison gardee = accepte ? null : raison;
		document.decider(gardee, dateMetier.maintenant().toOffsetDateTime());
		journal.enregistrer("/test/documents-pret-immobilier", "Décision simulée : " + type(document) + ", dossier " + dossierId
				+ ", cliente " + comptes.identifiantMasque(compte.getCustomerId()), Etat.RECU,
				accepte ? document.getEtat() : document.getEtat() + " (" + raison + ")");
		if (!accepte) {
			ouvertures.findById(compte.getDossierId()).map(Dossier::getEmail)
					.ifPresent(email -> messagerie.envoyerEmail(email, OBJET, TEXTE));
		}
		return vue(compte);
	}

	private List<DossierTest> vue(Compte compte) {
		return dossiers.findByCustomerIdOrderByIdDesc(compte.getCustomerId()).stream()
				.map(d -> new DossierTest(d.getId(), documents.findByDossierIdOrderById(d.getId()).stream()
						.filter(OutilsDocuments::justificatif)
						.map(x -> new DocumentTest(x.getId(), type(x), x.getEtat(), x.getRaison(), DateMetier.heureDeParis(x.getModifieLe())))
						.toList()))
				.toList();
	}

	/** CU-606 : un contrat d'assurance a sa propre page. */
	private static boolean justificatif(DocumentImmobilier document) {
		return document.getType() != TypeDocument.CONTRAT_ASSURANCE;
	}

	/** Le numéro distingue deux salaires ou deux crédits, sans le nom de la banque saisi par la cliente. */
	private static String type(DocumentImmobilier document) {
		return document.getType().titre + (document.getReference() == 0 ? "" : " n° " + document.getReference());
	}

	private static DemandeRefusee introuvable() {
		return new DemandeRefusee(HttpStatus.NOT_FOUND, INTROUVABLE);
	}

}
