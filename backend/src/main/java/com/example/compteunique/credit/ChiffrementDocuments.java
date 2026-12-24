package com.example.compteunique.credit;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.compteunique.credit.DocumentRefuse.Refus;

/**
 * CU-604 : chiffrement AES-256-GCM des justificatifs. Les vraies clés viennent de DOCUMENTS_CLES, fourni par la plateforme
 * hors du dépôt : « 1:clé,2:clé » (32 octets en base64). La plus récente chiffre, les autres servent encore à lire. Version
 * 0 : clé de test, publique, ignorée quand les outils de test sont désactivés. Sans clé, aucun dépôt.
 */
@Component
class ChiffrementDocuments {

	private static final Logger log = LoggerFactory.getLogger(ChiffrementDocuments.class);
	private static final String ALGORITHME = "AES/GCM/NoPadding";
	private static final int CLE_OCTETS = 32;
	private static final int IV_OCTETS = 12;
	private static final int SCEAU_BITS = 128;

	private final TreeMap<Integer, SecretKeySpec> cles = new TreeMap<>();
	private final SecureRandom hasard = new SecureRandom();

	ChiffrementDocuments(@Value("${app.documents.cles:}") String vraies, @Value("${app.documents.cle-test:}") String test,
			@Value("${app.fonctionnalites.outils-test:false}") boolean outilsTest) {
		if (outilsTest && !test.isBlank()) {
			cles.put(0, new SecretKeySpec(sha256(test), "AES"));
		}
		try {
			cles.putAll(lire(vraies));
		} catch (IllegalArgumentException e) {
			// Jamais la valeur ni le message d'origine, qui pourrait en citer une partie.
			cles.clear();
			log.error("documents du prêt immobilier : DOCUMENTS_CLES est mal écrite, aucun dépôt possible");
		}
	}

	private static Map<Integer, SecretKeySpec> lire(String vraies) {
		Map<Integer, SecretKeySpec> lues = new TreeMap<>();
		for (String entree : vraies.isBlank() ? new String[0] : vraies.strip().split("\\s*,\\s*")) {
			String[] parties = entree.split(":", 2);
			byte[] cle = Base64.getDecoder().decode(parties[parties.length - 1]);
			int version = Integer.parseInt(parties[0]);
			if (version < 1 || cle.length != CLE_OCTETS || lues.put(version, new SecretKeySpec(cle, "AES")) != null) {
				throw new IllegalArgumentException();
			}
		}
		return lues;
	}

	private static byte[] sha256(String texte) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(texte.getBytes(StandardCharsets.UTF_8));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	boolean disponible() {
		return !cles.isEmpty();
	}

	/** Version de la clé qui chiffre aujourd'hui. */
	int version() {
		return cles.lastKey();
	}

	/** contexte : ce que ces données sont ; déplacées ailleurs en base, elles ne se déchiffrent plus. */
	byte[] chiffrer(int version, String contexte, byte[] clair) {
		byte[] iv = new byte[IV_OCTETS];
		hasard.nextBytes(iv);
		try {
			Cipher aes = cipher(Cipher.ENCRYPT_MODE, version, contexte, iv);
			ByteBuffer sortie = ByteBuffer.allocate(IV_OCTETS + aes.getOutputSize(clair.length)).put(iv);
			aes.doFinal(ByteBuffer.wrap(clair), sortie);
			return sortie.array();
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Clé retirée, contenu modifié ou déplacé : illisible. */
	byte[] dechiffrer(int version, String contexte, byte[] chiffre) {
		if (!cles.containsKey(version)) {
			throw new DocumentRefuse(Refus.ILLISIBLE);
		}
		try {
			byte[] iv = Arrays.copyOf(chiffre, IV_OCTETS);
			return cipher(Cipher.DECRYPT_MODE, version, contexte, iv).doFinal(chiffre, IV_OCTETS, chiffre.length - IV_OCTETS);
		} catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new DocumentRefuse(Refus.ILLISIBLE);
		}
	}

	private Cipher cipher(int mode, int version, String contexte, byte[] iv) throws GeneralSecurityException {
		Cipher aes = Cipher.getInstance(ALGORITHME);
		aes.init(mode, cles.get(version), new GCMParameterSpec(SCEAU_BITS, iv));
		aes.updateAAD((version + ":" + contexte).getBytes(StandardCharsets.UTF_8));
		return aes;
	}

}
