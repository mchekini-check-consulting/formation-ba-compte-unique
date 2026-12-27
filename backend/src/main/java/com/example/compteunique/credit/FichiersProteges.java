package com.example.compteunique.credit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.credit.DocumentRefuse.Refus;
import com.example.compteunique.credit.DocumentsImmobiliers.Protection;
import com.example.compteunique.credit.DocumentsImmobiliers.Telechargement;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FichierDocument.Format;

/**
 * CU-604, partagé avec les justificatifs de virement (CU-707) : un fichier reçu est contrôlé, passé à l'antivirus et
 * chiffré ; rien n'est enregistré ici. Un refus est une DemandeRefusee, avec le message à afficher.
 */
@Component
public class FichiersProteges {

	private static final int NOM_MAX = 150;

	private final ControleFichier controle;
	private final Protection protection;

	FichiersProteges(ControleFichier controle, Protection protection) {
		this.controle = controle;
		this.protection = protection;
	}

	/** Une clé et un antivirus ; la limite de place dépend de chaque sorte de document. */
	public boolean disponible() {
		return protection.chiffrement.disponible() && protection.antivirus != null;
	}

	/** Outils de test activés : seulement des documents fictifs. */
	public boolean environnementTest() {
		return protection.outilsTest;
	}

	/** À appeler hors de toute transaction. contexte : le même est nécessaire pour relire le fichier. */
	public Chiffre preparer(UUID cliente, String contexte, List<MultipartFile> envoi) {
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
		Resultat resultat = antivirus(cliente, contenu);
		if (resultat != Resultat.AUCUN_VIRUS) {
			throw new DocumentRefuse(resultat == Resultat.VIRUS_TROUVE ? Refus.VIRUS : Refus.ANTIVIRUS_INDISPONIBLE);
		}
		ChiffrementDocuments chiffrement = protection.chiffrement;
		int version = chiffrement.version();
		return new Chiffre(format, contenu.length, version,
				chiffrement.chiffrer(version, contexte + ":nom", nom.getBytes(StandardCharsets.UTF_8)),
				chiffrement.chiffrer(version, contexte + ":contenu", contenu));
	}

	public Telechargement lire(String contexte, Format format, int versionCle, byte[] nom, byte[] contenu) {
		byte[] clair = protection.chiffrement.dechiffrer(versionCle, contexte + ":contenu", contenu);
		return new Telechargement(nom(contexte, format, versionCle, nom), format, clair);
	}

	String nom(String contexte, Format format, int versionCle, byte[] nom) {
		return avecExtension(new String(protection.chiffrement.dechiffrer(versionCle, contexte + ":nom", nom),
				StandardCharsets.UTF_8), format);
	}

	private Resultat antivirus(UUID cliente, byte[] contenu) {
		try {
			return protection.antivirus.controler(cliente, contenu);
		} catch (RuntimeException panne) {
			return Resultat.INDISPONIBLE;
		}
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

}
