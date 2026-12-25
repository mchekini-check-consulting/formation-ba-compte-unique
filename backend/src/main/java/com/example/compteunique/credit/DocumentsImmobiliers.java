package com.example.compteunique.credit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.AccesDocument.Acces;
import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.credit.DocumentImmobilier.Etat;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.DocumentRefuse.Refus;
import com.example.compteunique.credit.DocumentsDemandes.Demande;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FichierDocument.Format;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-604 : justificatifs d'un dossier de prêt immobilier. Un fichier est contrôlé, passé à l'antivirus et chiffré avant
 * d'ouvrir la transaction qui l'enregistre : un refus n'enregistre rien. L'état est celui du document, pas de ses fichiers.
 */
@Service
@Loggable
public class DocumentsImmobiliers {

	static final int FICHIERS_MAX = 5;
	static final long MO = 1024 * 1024;
	static final long DOSSIER_MAX = 100 * MO;

	static final String PLUS_UTILE = "Ce document n'est plus utile pour votre dossier. Vous pouvez le supprimer.";

	private static final int NOM_MAX = 150;
	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final DossiersImmobiliers acces;
	private final SituationsDeclarees situations;
	private final DocumentsDemandes demandes;
	private final Stockage stockage;
	private final ControleFichier controle;
	private final Protection protection;
	private final TraceDocuments trace;
	private final AlertesEquipe alertes;
	private final DateMetier dateMetier;
	private final TransactionTemplate transaction;

	public DocumentsImmobiliers(DossiersImmobiliers acces, SituationsDeclarees situations, DocumentsDemandes demandes,
			Stockage stockage, ControleFichier controle, Protection protection, TraceDocuments trace, AlertesEquipe alertes,
			DateMetier dateMetier, TransactionTemplate transaction) {
		this.acces = acces;
		this.situations = situations;
		this.demandes = demandes;
		this.stockage = stockage;
		this.controle = controle;
		this.protection = protection;
		this.trace = trace;
		this.alertes = alertes;
		this.dateMetier = dateMetier;
		this.transaction = transaction;
	}

	@Component
	record Stockage(DossierImmobilierRepository dossiers, DocumentImmobilierRepository documents,
			FichierDocumentRepository fichiers) {
	}

	/** Les trois conditions d'un dépôt : une clé, un antivirus et une limite de place. */
	@Component
	static class Protection {

		private final ChiffrementDocuments chiffrement;
		private final Antivirus antivirus;
		private final Long limiteTotaleMo;
		private final boolean outilsTest;

		Protection(ChiffrementDocuments chiffrement, ObjectProvider<Antivirus> antivirus,
				@Value("${app.documents.limite-totale-mo:}") Long limiteTotaleMo,
				@Value("${app.fonctionnalites.outils-test:false}") boolean outilsTest) {
			this.chiffrement = chiffrement;
			this.antivirus = antivirus.getIfAvailable();
			this.limiteTotaleMo = limiteTotaleMo;
			this.outilsTest = outilsTest;
		}

		boolean complete() {
			return chiffrement.disponible() && antivirus != null && limiteTotaleMo != null;
		}

	}

	/** A_DEPOSER : rien de déposé ; PLUS_TARD : logement pas encore trouvé ; PLUS_DEMANDE : déposé, mais devenu inutile. */
	public enum EtatAffiche {
		A_DEPOSER, RECU, ACCEPTE, A_REMPLACER, PLUS_TARD, PLUS_DEMANDE
	}

	/** nom : vide si la clé de ce fichier n'est plus disponible. */
	public record VueFichier(Long id, String nom, Format format, int taille, OffsetDateTime deposeLe) {
	}

	/** cle : à renvoyer pour déposer ; utilite : vide pour un document qui n'est plus demandé ; le : date du dernier dépôt ou de la décision. */
	public record VueDocument(String cle, String titre, String aFournir, String utilite, EtatAffiche etat, String raison,
			OffsetDateTime le, boolean depot, boolean suppression, List<VueFichier> fichiers) {
	}

	/** messageDepot : raison si aucun dépôt n'est possible. */
	public record Vue(int recus, int obligatoires, boolean complet, String messageDepot, boolean environnementTest,
			boolean aucunCompteAilleurs, boolean choixComptesPossible, List<VueDocument> documents) {
	}

	public record Telechargement(String nom, Format format, byte[] contenu) {
	}

	public record AutresBanques(Boolean aucun) {
	}

	private record Cle(TypeDocument type, long reference) {

		static Cle lire(String texte) {
			try {
				int tiret = texte.lastIndexOf('-');
				return new Cle(TypeDocument.valueOf(texte.substring(0, tiret)), Long.parseLong(texte.substring(tiret + 1)));
			} catch (IllegalArgumentException | IndexOutOfBoundsException e) {
				throw new DocumentRefuse(Refus.INTROUVABLE);
			}
		}

		static String ecrire(TypeDocument type, long reference) {
			return type + "-" + reference;
		}

	}

	public Vue consulter(String jetonSession, long id) {
		Compte compte = acces.compte(jetonSession);
		return transaction.execute(t -> vue(lire(compte, id, Acces.CONSULTATION), compte));
	}

	@LogMetier(message = "justificatif déposé", messageEchec = "dépôt d'un justificatif refusé")
	public Vue deposer(String jetonSession, long id, String cle, List<MultipartFile> envoi) {
		Compte compte = acces.compte(jetonSession);
		Cle demandee = Cle.lire(cle);
		boolean remplace = transaction.execute(t -> stockage.documents()
				.findByDossierIdAndTypeAndReference(lire(compte, id, Acces.DEPOT).getId(), demandee.type(), demandee.reference())
				.filter(d -> d.getEtat() == Etat.A_REMPLACER).isPresent());
		Acces quoi = remplace ? Acces.REMPLACEMENT : Acces.DEPOT;
		return trace.suivre(quoi, id, demandee.type(), () -> {
			transaction.executeWithoutResult(t -> deposable(lire(compte, id, quoi), compte, demandee));
			Chiffre chiffre = preparer(compte, id, demandee, envoi);
			return transaction.execute(t -> {
				DossierImmobilier dossier = verrouiller(compte, id);
				enregistrer(dossier, deposable(dossier, compte, demandee), demandee, chiffre);
				dossier.prolonger(maintenant());
				trace.reussi(quoi, id, demandee.type());
				return vue(dossier, compte);
			});
		});
	}

	/** Un document « Reçu », ou déposé pour rien ; le dernier fichier supprimé, le document redevient « À déposer ». */
	@LogMetier(message = "justificatif supprimé", messageEchec = "suppression d'un justificatif refusée")
	public Vue supprimer(String jetonSession, long id, long fichier) {
		Compte compte = acces.compte(jetonSession);
		FichierDocumentRepository.Proprietaire p = trouver(compte, id, fichier, Acces.SUPPRESSION);
		if (p.type() == TypeDocument.CONTRAT_ASSURANCE) {
			throw new DocumentRefuse(Refus.INTROUVABLE);
		}
		return trace.suivre(Acces.SUPPRESSION, id, p.type(), () -> transaction.execute(t -> {
			DossierImmobilier dossier = verrouiller(compte, id);
			DocumentImmobilier document = stockage.documents().findById(p.documentId())
					.orElseThrow(() -> new DocumentRefuse(Refus.INTROUVABLE));
			Refus refus = refusSuppression(document, plusTard(dossier, document.getType()),
					demande(dossier, compte, new Cle(document.getType(), document.getReference())) == null);
			if (refus != null) {
				throw new DocumentRefuse(refus);
			}
			stockage.fichiers().effacer(fichier);
			if (stockage.fichiers().countByDocumentId(document.getId()) == 0) {
				stockage.documents().delete(document);
			}
			trace.reussi(Acces.SUPPRESSION, id, p.type());
			return vue(dossier, compte);
		}));
	}

	@LogMetier(message = "justificatif téléchargé", messageEchec = "téléchargement d'un justificatif refusé")
	public Telechargement telecharger(String jetonSession, long id, long fichier) {
		Compte compte = acces.compte(jetonSession);
		FichierDocumentRepository.Proprietaire p = trouver(compte, id, fichier, Acces.TELECHARGEMENT);
		return trace.suivre(Acces.TELECHARGEMENT, id, p.type(), () -> {
			FichierDocument f = stockage.fichiers().findById(fichier).orElseThrow(() -> new DocumentRefuse(Refus.INTROUVABLE));
			DocumentImmobilier document = stockage.documents().findById(p.documentId())
					.orElseThrow(() -> new DocumentRefuse(Refus.INTROUVABLE));
			String contexte = contexte(id, document.getType(), document.getReference());
			ChiffrementDocuments chiffrement = protection.chiffrement;
			byte[] contenu = chiffrement.dechiffrer(f.getVersionCle(), contexte + ":contenu", f.getContenu());
			String nom = texte(chiffrement.dechiffrer(f.getVersionCle(), contexte + ":nom", f.getNom()));
			trace.reussi(Acces.TELECHARGEMENT, id, p.type());
			return new Telechargement(avecExtension(nom, f.getFormat()), f.getFormat(), contenu);
		});
	}

	/** CU-606 : dépôt d'un contrat d'assurance, avec la même trace que les autres documents. */
	<T> T suivreContrat(long id, Supplier<T> depot) {
		return trace.suivre(Acces.DEPOT, id, TypeDocument.CONTRAT_ASSURANCE, depot);
	}

	/** Contrôlé, passé à l'antivirus et chiffré, hors de toute transaction. */
	Chiffre preparerContrat(Compte compte, long id, long reference, List<MultipartFile> envoi) {
		if (!protection.complete()) {
			throw new DocumentRefuse(Refus.DEPOT_INDISPONIBLE);
		}
		return preparer(compte, id, new Cle(TypeDocument.CONTRAT_ASSURANCE, reference), envoi);
	}

	/** Un document par dépôt : le contrat confirmé reste à côté de celui qui est étudié. */
	long prochainContrat(long id) {
		return 1 + contrats(id).mapToLong(DocumentImmobilier::getReference).max().orElse(0);
	}

	Long enregistrerContrat(DossierImmobilier dossier, long reference, Chiffre chiffre) {
		Long document = enregistrer(dossier, null, new Cle(TypeDocument.CONTRAT_ASSURANCE, reference), chiffre);
		trace.reussi(Acces.DEPOT, dossier.getId(), TypeDocument.CONTRAT_ASSURANCE);
		return document;
	}

	void effacerContrat(long id, Long documentId) {
		stockage.fichiers().effacerDuDocument(documentId);
		stockage.documents().findById(documentId).ifPresent(stockage.documents()::delete);
		trace.reussi(Acces.SUPPRESSION, id, TypeDocument.CONTRAT_ASSURANCE);
	}

	VueFichier contrat(long id, Long documentId) {
		DocumentImmobilier document = contrats(id).filter(d -> d.getId().equals(documentId)).findFirst().orElseThrow();
		return stockage.fichiers().resumes(id).stream().filter(f -> f.documentId().equals(documentId)).findFirst()
				.map(f -> new VueFichier(f.id(), nom(id, document, f), f.format(), f.taille(), DateMetier.heureDeParis(f.deposeLe())))
				.orElseThrow();
	}

	private Stream<DocumentImmobilier> contrats(long id) {
		return stockage.documents().findByDossierIdOrderById(id).stream()
				.filter(d -> d.getType() == TypeDocument.CONTRAT_ASSURANCE);
	}

	/** « Je n'ai aucun compte dans une autre banque » : les relevés ne sont plus demandés. */
	@LogMetier(message = "comptes dans d'autres banques déclarés", messageEchec = "déclaration des autres banques refusée")
	public Vue declarerAutresBanques(String jetonSession, long id, AutresBanques reponse) {
		Compte compte = acces.compte(jetonSession);
		return transaction.execute(t -> {
			lire(compte, id, Acces.CONSULTATION);
			DossierImmobilier dossier = verrouiller(compte, id);
			Refus refus = refusDossier(dossier, compte);
			if (refus != null) {
				throw new DocumentRefuse(refus);
			}
			dossier.declarerAucunCompteAilleurs(Boolean.TRUE.equals(reponse.aucun()));
			return vue(dossier, compte);
		});
	}

	/** Dossier de cette cliente ; celui d'une autre est « introuvable », et la tentative est gardée. */
	private DossierImmobilier lire(Compte compte, long id, Acces quoi) {
		return stockage.dossiers().findByIdAndCustomerId(id, compte.getCustomerId()).orElseThrow(() -> {
			if (stockage.dossiers().existsById(id)) {
				trace.intrusion(quoi, id, null, compte.getCustomerId());
			}
			return new DocumentRefuse(Refus.INTROUVABLE);
		});
	}

	private DossierImmobilier verrouiller(Compte compte, long id) {
		return stockage.dossiers().verrouiller(id, compte.getCustomerId())
				.orElseThrow(() -> new DocumentRefuse(Refus.INTROUVABLE));
	}

	private FichierDocumentRepository.Proprietaire trouver(Compte compte, long id, long fichier, Acces quoi) {
		UUID cliente = compte.getCustomerId();
		lire(compte, id, quoi);
		FichierDocumentRepository.Proprietaire p = stockage.fichiers().proprietaire(fichier)
				.orElseThrow(() -> new DocumentRefuse(Refus.INTROUVABLE));
		if (!p.customerId().equals(cliente)) {
			trace.intrusion(quoi, p.dossierId(), p.type(), cliente);
		}
		if (p.dossierId() != id) {
			throw new DocumentRefuse(Refus.INTROUVABLE);
		}
		return p;
	}

	private Refus refusDossier(DossierImmobilier dossier, Compte compte) {
		if (!compte.isActif()) {
			return Refus.COMPTE_CLOTURE;
		}
		return dossier.estConfirme(situations.version(dossier.getCustomerId())) ? null : Refus.A_CONFIRMER;
	}

	private Refus refusDepot(DossierImmobilier dossier, Compte compte) {
		Refus refus = refusDossier(dossier, compte);
		return refus == null && !protection.complete() ? Refus.DEPOT_INDISPONIBLE : refus;
	}

	private Demande demande(DossierImmobilier dossier, Compte compte, Cle cle) {
		return demandes.lister(dossier, compte).stream()
				.filter(d -> d.type() == cle.type() && d.reference() == cle.reference()).findFirst().orElse(null);
	}

	/** Document où ajouter un fichier ; null s'il n'existe pas encore. */
	private DocumentImmobilier deposable(DossierImmobilier dossier, Compte compte, Cle cle) {
		Refus refus = refusDepot(dossier, compte);
		DocumentImmobilier document = stockage.documents()
				.findByDossierIdAndTypeAndReference(dossier.getId(), cle.type(), cle.reference()).orElse(null);
		if (refus == null && plusTard(dossier, cle.type())) {
			refus = Refus.PLUS_TARD;
		} else if (refus == null && demande(dossier, compte, cle) == null) {
			refus = Refus.PLUS_DEMANDE;
		} else if (refus == null && document != null && document.getEtat() == Etat.ACCEPTE) {
			refus = Refus.ACCEPTE;
		} else if (refus == null && document != null && document.getEtat() == Etat.RECU
				&& stockage.fichiers().countByDocumentId(document.getId()) >= FICHIERS_MAX) {
			refus = Refus.NOMBRE_MAX;
		}
		if (refus != null) {
			throw new DocumentRefuse(refus);
		}
		return document;
	}

	private Chiffre preparer(Compte compte, long id, Cle cle, List<MultipartFile> envoi) {
		if (envoi == null || envoi.size() != 1) {
			throw new DocumentRefuse(Refus.UN_SEUL_FICHIER);
		}
		MultipartFile fichier = envoi.get(0);
		if (fichier.getSize() > ControleFichier.TAILLE_MAX) {
			throw new DocumentRefuse(Refus.TROP_LOURD);
		}
		String nom = nettoyer(fichier.getOriginalFilename());
		byte[] contenu = octets(fichier);
		Format format = controle.controler(nom, contenu);
		Resultat resultat = antivirus(compte, contenu);
		if (resultat != Resultat.AUCUN_VIRUS) {
			throw new DocumentRefuse(resultat == Resultat.VIRUS_TROUVE ? Refus.VIRUS : Refus.ANTIVIRUS_INDISPONIBLE);
		}
		ChiffrementDocuments chiffrement = protection.chiffrement;
		int version = chiffrement.version();
		String contexte = contexte(id, cle.type(), cle.reference());
		return new Chiffre(format, contenu.length, version,
				chiffrement.chiffrer(version, contexte + ":nom", nom.getBytes(StandardCharsets.UTF_8)),
				chiffrement.chiffrer(version, contexte + ":contenu", contenu));
	}

	private Resultat antivirus(Compte compte, byte[] contenu) {
		try {
			return protection.antivirus.controler(compte.getCustomerId(), contenu);
		} catch (RuntimeException panne) {
			return Resultat.INDISPONIBLE;
		}
	}

	/** Les anciens fichiers d'un document « À remplacer » partent avec l'arrivée du nouveau, et ne comptent plus dans la place. */
	private Long enregistrer(DossierImmobilier dossier, DocumentImmobilier existant, Cle cle, Chiffre chiffre) {
		OffsetDateTime quand = maintenant();
		DocumentImmobilier document = existant;
		if (document == null) {
			document = stockage.documents().save(new DocumentImmobilier(dossier.getId(), cle.type(), cle.reference(), quand));
		} else if (document.getEtat() == Etat.A_REMPLACER) {
			stockage.fichiers().effacerDuDocument(document.getId());
		}
		document.recevoir(quand);
		stockage.fichiers().verrouillerPlace();
		if (stockage.fichiers().placeDuDossier(dossier.getId()) + chiffre.taille() > DOSSIER_MAX) {
			throw new DocumentRefuse(Refus.PLACE_DOSSIER);
		}
		if (stockage.fichiers().placeTotale() + chiffre.taille() > protection.limiteTotaleMo * MO) {
			// Le jour fait partie du message : une seule alerte par jour.
			alertes.signalerUneFois("Documents du prêt immobilier", "Place maximum atteinte le "
					+ dateMetier.aujourdhui().format(JOUR) + " (" + protection.limiteTotaleMo
					+ " Mo) : les dépôts de documents sont refusés. Agrandir la base, puis la limite DOCUMENTS_LIMITE_TOTALE_MO.");
			throw new DocumentRefuse(Refus.LIMITE_TOTALE);
		}
		stockage.fichiers().save(new FichierDocument(document.getId(), chiffre, quand));
		return document.getId();
	}

	private static boolean plusTard(DossierImmobilier dossier, TypeDocument type) {
		return type.logement && dossier.getBien().avancement() == Avancement.JE_CHERCHE;
	}

	/** plusDemande : un document inutile peut toujours être supprimé. */
	private static Refus refusSuppression(DocumentImmobilier document, boolean plusTard, boolean plusDemande) {
		if (plusDemande || document.getEtat() == Etat.RECU || plusTard && document.getEtat() == Etat.A_REMPLACER) {
			return null;
		}
		return document.getEtat() == Etat.ACCEPTE ? Refus.ACCEPTE : Refus.A_REMPLACER;
	}

	private Vue vue(DossierImmobilier dossier, Compte compte) {
		Map<String, DocumentImmobilier> deposes = new HashMap<>();
		List<DocumentImmobilier> ordre = stockage.documents().findByDossierIdOrderById(dossier.getId()).stream()
				.filter(d -> d.getType() != TypeDocument.CONTRAT_ASSURANCE).toList();
		ordre.forEach(d -> deposes.put(Cle.ecrire(d.getType(), d.getReference()), d));
		Map<Long, List<FichierDocumentRepository.Resume>> fichiers = stockage.fichiers().resumes(dossier.getId()).stream()
				.collect(Collectors.groupingBy(FichierDocumentRepository.Resume::documentId));
		Refus refus = refusDepot(dossier, compte);
		List<VueDocument> documents = new ArrayList<>();
		for (Demande demande : demandes.lister(dossier, compte)) {
			DocumentImmobilier depose = deposes.remove(Cle.ecrire(demande.type(), demande.reference()));
			documents.add(vue(dossier, demande, depose, false, refus == null, fichiers));
		}
		int obligatoires = documents.size();
		int recus = (int) documents.stream().filter(d -> d.etat() == EtatAffiche.RECU || d.etat() == EtatAffiche.ACCEPTE).count();
		// Le reste a été déposé, mais n'est plus dans la liste.
		List<DocumentImmobilier> retires = ordre.stream().filter(deposes::containsValue).toList();
		retires.forEach(d -> documents.add(vue(dossier,
				new Demande(d.getType(), d.getReference(), titreRetire(d, retires), d.getType().aFournir), d, true, false, fichiers)));
		return new Vue(recus, obligatoires,
				recus == obligatoires && dossier.getBien().avancement() != Avancement.JE_CHERCHE,
				refus == null ? null : refus.message, protection.outilsTest, dossier.isAucunCompteAilleurs(),
				refusDossier(dossier, compte) == null, documents);
	}

	/** Deux salaires retirés : « salaire retiré 1 » et « 2 », dans l'ordre des dépôts ; rien d'eux n'est gardé pour cela. */
	private static String titreRetire(DocumentImmobilier document, List<DocumentImmobilier> retires) {
		TypeDocument type = document.getType();
		List<DocumentImmobilier> semblables = retires.stream().filter(d -> d.getType() == type).toList();
		String objet = switch (type) {
			case SALAIRE -> "salaire retiré";
			case CREDIT -> "crédit retiré";
			case EPARGNE -> "épargne retirée";
			default -> null;
		};
		return objet == null || semblables.size() == 1 ? type.titre
				: type.titre + " : " + objet + " " + (semblables.indexOf(document) + 1);
	}

	private VueDocument vue(DossierImmobilier dossier, Demande demande, DocumentImmobilier depose, boolean plusDemande,
			boolean depotPossible, Map<Long, List<FichierDocumentRepository.Resume>> fichiers) {
		TypeDocument type = demande.type();
		String cle = Cle.ecrire(type, demande.reference());
		boolean plusTard = plusTard(dossier, type);
		if (depose == null) {
			return new VueDocument(cle, demande.titre(), demande.aFournir(), type.utilite,
					plusTard ? EtatAffiche.PLUS_TARD : EtatAffiche.A_DEPOSER, null, null, depotPossible && !plusTard, false,
					List.of());
		}
		List<VueFichier> mesFichiers = fichiers.getOrDefault(depose.getId(), List.of()).stream()
				.map(f -> new VueFichier(f.id(), nom(dossier.getId(), depose, f), f.format(), f.taille(),
						DateMetier.heureDeParis(f.deposeLe())))
				.toList();
		boolean placeLibre = depose.getEtat() == Etat.A_REMPLACER
				|| depose.getEtat() == Etat.RECU && mesFichiers.size() < FICHIERS_MAX;
		// Un document du logement déposé avant « Je cherche » garde son état.
		boolean inutile = plusDemande && !plusTard;
		return new VueDocument(cle, demande.titre(), inutile ? PLUS_UTILE : demande.aFournir(), inutile ? null : type.utilite,
				inutile ? EtatAffiche.PLUS_DEMANDE : EtatAffiche.valueOf(depose.getEtat().name()),
				depose.getRaison() == null ? null : depose.getRaison().texte, DateMetier.heureDeParis(depose.getModifieLe()),
				depotPossible && !plusTard && placeLibre, refusSuppression(depose, plusTard, plusDemande) == null, mesFichiers);
	}

	private String nom(long dossierId, DocumentImmobilier document, FichierDocumentRepository.Resume f) {
		try {
			return avecExtension(texte(protection.chiffrement.dechiffrer(f.versionCle(),
					contexte(dossierId, document.getType(), document.getReference()) + ":nom", f.nom())), f.format());
		} catch (DocumentRefuse illisible) {
			return null;
		}
	}

	private static String contexte(long dossierId, TypeDocument type, long reference) {
		return dossierId + ":" + Cle.ecrire(type, reference);
	}

	private static String texte(byte[] octets) {
		return new String(octets, StandardCharsets.UTF_8);
	}

	/** Sans dossier du poste ni caractère invisible ; la fin du nom est gardée. */
	private static String nettoyer(String nom) {
		String propre = (nom == null ? "" : nom).replaceAll(".*[/\\\\]", "").replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
		return propre.length() <= NOM_MAX ? propre : propre.substring(propre.length() - NOM_MAX);
	}

	/** Une photo nommée .png qui est en réalité un JPEG est rendue en .jpg. */
	private static String avecExtension(String nom, Format format) {
		String fin = nom.substring(nom.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
		return fin.equals(format.extension) || format == Format.JPEG && "jpeg".equals(fin) ? nom
				: nom.substring(0, nom.lastIndexOf('.') + 1) + format.extension;
	}

	private static byte[] octets(MultipartFile fichier) {
		try {
			return fichier.getBytes();
		} catch (IOException e) {
			throw new DocumentRefuse(Refus.ABIME);
		}
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
