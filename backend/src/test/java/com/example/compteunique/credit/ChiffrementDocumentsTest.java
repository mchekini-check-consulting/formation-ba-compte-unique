package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// CU-604 : chiffrement des justificatifs. Clés fabriquées ici, sans aucune valeur.
class ChiffrementDocumentsTest {

	private static final byte[] CLAIR = "Bulletin fictif".getBytes(StandardCharsets.UTF_8);
	private static final String CLE_1 = cle(1);
	private static final String CLE_2 = cle(2);

	private static String cle(int graine) {
		byte[] octets = new byte[32];
		Arrays.fill(octets, (byte) graine);
		return Base64.getEncoder().encodeToString(octets);
	}

	private static ChiffrementDocuments avec(String vraies) {
		return new ChiffrementDocuments(vraies, "", false);
	}

	@Test
	@DisplayName("Illisible sans la clé, avec une autre clé, ou une fois modifié ou déplacé")
	void illisible() {
		ChiffrementDocuments c = avec("1:" + CLE_1);
		byte[] chiffre = c.chiffrer(1, "7:IMPOTS-0:contenu", CLAIR);
		assertThat(new String(chiffre, StandardCharsets.ISO_8859_1)).doesNotContain("Bulletin", "fictif");
		assertThat(c.chiffrer(1, "7:IMPOTS-0:contenu", CLAIR)).as("jamais deux fois le même").isNotEqualTo(chiffre);
		assertThat(c.dechiffrer(1, "7:IMPOTS-0:contenu", chiffre)).isEqualTo(CLAIR);

		assertThatThrownBy(() -> c.dechiffrer(1, "8:IMPOTS-0:contenu", chiffre)).isInstanceOf(DocumentRefuse.class);
		assertThatThrownBy(() -> avec("1:" + CLE_2).dechiffrer(1, "7:IMPOTS-0:contenu", chiffre)).isInstanceOf(DocumentRefuse.class);
		assertThatThrownBy(() -> avec("").dechiffrer(1, "7:IMPOTS-0:contenu", chiffre)).isInstanceOf(DocumentRefuse.class);
		assertThatThrownBy(() -> c.dechiffrer(1, "7:IMPOTS-0:contenu", new byte[5])).isInstanceOf(DocumentRefuse.class);
		chiffre[chiffre.length - 1] ^= 1;
		assertThatThrownBy(() -> c.dechiffrer(1, "7:IMPOTS-0:contenu", chiffre)).isInstanceOf(DocumentRefuse.class);
	}

	@Test
	@DisplayName("Nouvelle clé : la plus récente chiffre, l'ancienne sert encore à lire")
	void nouvelleCle() {
		byte[] ancien = avec("1:" + CLE_1).chiffrer(1, "x", CLAIR);
		ChiffrementDocuments c = avec("2:" + CLE_2 + ", 1:" + CLE_1);
		assertThat(c.version()).isEqualTo(2);
		assertThat(c.dechiffrer(1, "x", ancien)).isEqualTo(CLAIR);
	}

	@Test
	@DisplayName("Clé de test : seulement avec les outils de test, et jamais avant une vraie clé")
	void cleDeTest() {
		assertThat(new ChiffrementDocuments("", "cle-de-test", true).version()).isZero();
		assertThat(new ChiffrementDocuments("1:" + CLE_1, "cle-de-test", true).version()).isEqualTo(1);
		assertThat(new ChiffrementDocuments("", "cle-de-test", false).disponible()).isFalse();
		assertThat(new ChiffrementDocuments("", "", true).disponible()).isFalse();
	}

	@Test
	@DisplayName("Clés mal écrites : aucune n'est utilisée")
	void malEcrites() {
		for (String faux : new String[] { CLE_1, "0:" + CLE_1, "x:" + CLE_1, "1:pas du base64 !", "1:YWJj",
				"1:" + CLE_1 + ",1:" + CLE_2 }) {
			assertThat(new ChiffrementDocuments(faux, "cle-de-test", true).disponible()).isFalse();
		}
	}

}
