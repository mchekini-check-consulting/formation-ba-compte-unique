package com.example.compteunique.virement;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.credit.DocumentsImmobiliers.Telechargement;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FichiersProteges;

/** CU-707 : justificatif d'une demande, mêmes contrôles et même chiffrement que ceux du prêt immobilier (CU-604). */
@Component
class JustificatifsVirement {

	static final String DEPOT_IMPOSSIBLE = "Le dépôt de documents est indisponible : votre virement ne peut pas partir pour "
			+ "le moment. Rien n'a été débité.";
	static final String MANQUANT = "Ajoutez un justificatif.";
	static final String INTROUVABLE = "Document introuvable";

	private static final long OCTETS_PAR_MO = 1024L * 1024;

	private final FichiersProteges fichiers;
	private final JustificatifVirementRepository justificatifs;
	private final Long limiteTotaleMo;

	JustificatifsVirement(FichiersProteges fichiers, JustificatifVirementRepository justificatifs,
			@Value("${app.documents.limite-virements-mo:}") Long limiteTotaleMo) {
		this.fichiers = fichiers;
		this.justificatifs = justificatifs;
		this.limiteTotaleMo = limiteTotaleMo;
	}

	/** Une clé, un antivirus et de la place. */
	boolean disponible() {
		return fichiers.disponible() && limiteTotaleMo != null && justificatifs.placeTotale() < limiteTotaleMo * OCTETS_PAR_MO;
	}

	boolean environnementTest() {
		return fichiers.environnementTest();
	}

	/** À appeler hors de toute transaction : contrôle, antivirus et chiffrement ; rien n'est enregistré. */
	Chiffre preparer(UUID cliente, UUID cle, List<MultipartFile> envoi) {
		if (!disponible()) {
			throw new DemandeRefusee(HttpStatus.SERVICE_UNAVAILABLE, DEPOT_IMPOSSIBLE);
		}
		if (envoi == null || envoi.isEmpty()) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MANQUANT);
		}
		Chiffre chiffre = fichiers.preparer(cliente, contexte(cliente, cle), envoi);
		// shortcut: des dépôts simultanés peuvent dépasser la limite de quelques fichiers, à verrouiller si la place devient critique
		if (justificatifs.placeTotale() + chiffre.taille() > limiteTotaleMo * OCTETS_PAR_MO) {
			throw new DemandeRefusee(HttpStatus.SERVICE_UNAVAILABLE, DEPOT_IMPOSSIBLE);
		}
		return chiffre;
	}

	void enregistrer(DemandeVirement demande, Chiffre chiffre, OffsetDateTime le) {
		justificatifs.save(new JustificatifVirement(demande.getId(), chiffre, le));
	}

	Telechargement lire(DemandeVirement demande) {
		JustificatifVirement j = justificatifs.findById(demande.getId())
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INTROUVABLE));
		return fichiers.lire(contexte(demande.getCustomerId(), demande.getCle()), j.getFormat(), j.getVersionCle(), j.getNom(),
				j.getContenu());
	}

	void effacer(DemandeVirement demande) {
		justificatifs.effacer(demande.getId());
	}

	/** Lié à la demande : un fichier copié sur une autre ligne de la base ne peut pas être lu. */
	private static String contexte(UUID cliente, UUID cle) {
		return "virement:" + cliente + ":" + cle;
	}

}
