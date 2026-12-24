package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;

import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.credit.DocumentRefuse.Refus;
import com.example.compteunique.credit.FichierDocument.Format;

// CU-604 : contrôle du contenu réel des fichiers déposés.
class ControleFichierTest {

	private final ControleFichier controle = new ControleFichier();

	private Refus refus(String nom, byte[] contenu) {
		DocumentRefuse refus = catchThrowableOfType(DocumentRefuse.class, () -> controle.controler(nom, contenu));
		return refus == null ? null : refus.getRefus();
	}

	@Test
	@DisplayName("PDF, PNG et JPEG acceptés d'après leur contenu, même mal nommés entre eux")
	void acceptes() {
		assertThat(controle.controler("releve.pdf", FichiersFictifs.pdf())).isEqualTo(Format.PDF);
		assertThat(controle.controler("releve.PDF", FichiersFictifs.pdf(3, null, CompressParameters.NO_COMPRESSION)))
				.isEqualTo(Format.PDF);
		assertThat(controle.controler("photo.png", FichiersFictifs.image("png", 1500, 1200))).isEqualTo(Format.PNG);
		assertThat(controle.controler("photo.jpeg", FichiersFictifs.image("jpg", 1500, 1200))).isEqualTo(Format.JPEG);
		assertThat(controle.controler("photo.png", FichiersFictifs.image("jpg", 60, 40))).isEqualTo(Format.JPEG);
	}

	@Test
	@DisplayName("10 Mo exactement : accepté ; 1 octet de plus : refusé")
	void taille() {
		assertThat(controle.controler("gros.pdf", FichiersFictifs.pdfDe(10 * 1024 * 1024))).isEqualTo(Format.PDF);
		assertThat(refus("gros.pdf", FichiersFictifs.pdfDe(10 * 1024 * 1024 + 1))).isEqualTo(Refus.TROP_LOURD);
	}

	@Test
	@DisplayName("Fichier vide, texte renommé en .pdf, autre extension : refusés avec la raison")
	void formats() {
		assertThat(refus("a.pdf", new byte[0])).isEqualTo(Refus.VIDE);
		assertThat(refus("a.pdf", "Bonjour".getBytes(StandardCharsets.UTF_8))).isEqualTo(Refus.FORMAT);
		assertThat(refus("a.exe", FichiersFictifs.pdf())).isEqualTo(Refus.FORMAT);
		assertThat(refus("sans extension", FichiersFictifs.pdf())).isEqualTo(Refus.FORMAT);
	}

	@Test
	@DisplayName("PDF coupé, sans page ou illisible, image coupée ou sans contenu : abîmés")
	void abimes() {
		byte[] pdf = FichiersFictifs.pdf(3, null, CompressParameters.NO_COMPRESSION);
		assertThat(refus("a.pdf", Arrays.copyOf(pdf, pdf.length / 2))).isEqualTo(Refus.ABIME);
		assertThat(refus("a.pdf", FichiersFictifs.pdf(0, null, CompressParameters.NO_COMPRESSION))).isEqualTo(Refus.ABIME);
		assertThat(refus("a.pdf", "%PDF-1.7\nn'importe quoi\n%%EOF".getBytes(StandardCharsets.UTF_8))).isEqualTo(Refus.ABIME);
		for (String format : new String[] { "png", "jpg" }) {
			byte[] image = FichiersFictifs.image(format, 400, 300);
			assertThat(refus("a." + format, Arrays.copyOf(image, image.length / 2))).as(format).isEqualTo(Refus.ABIME);
			assertThat(refus("a." + format, Arrays.copyOf(image, 12))).as(format).isEqualTo(Refus.ABIME);
		}
	}

	@Test
	@DisplayName("Mot de passe demandé à l'ouverture : refusé ; impression et modification limitées seulement : accepté")
	void motDePasse() {
		for (CompressParameters c : new CompressParameters[] { CompressParameters.DEFAULT_COMPRESSION,
				CompressParameters.NO_COMPRESSION }) {
			assertThat(refus("a.pdf", FichiersFictifs.pdf(2, "ouverture-fictive", c))).isEqualTo(Refus.MOT_DE_PASSE);
			assertThat(controle.controler("a.pdf", FichiersFictifs.pdf(2, "", c))).isEqualTo(Format.PDF);
		}
	}

	@Test
	@DisplayName("PDF piégé qui se décompresse en 300 Mo, ou contrôle trop long : refusés, sans remplir la mémoire")
	void limites() {
		byte[] piege = FichiersFictifs.pdfPiege(300);
		assertThat(piege.length).isLessThan(1024 * 1024);
		assertThat(refus("a.pdf", piege)).isEqualTo(Refus.TROP_COMPLEXE);
		assertThat(LecturePdf.controler(FichiersFictifs.pdf(), -1, ControleFichier.PDF_OCTETS)).isEqualTo(Refus.TROP_COMPLEXE);
		assertThat(LecturePdf.controler(FichiersFictifs.pdf(), 10_000, 10)).isEqualTo(Refus.TROP_COMPLEXE);
	}

	@Test
	@DisplayName("Image de plus de 50 millions de pixels : refusée avant d'être lue")
	void imageGeante() {
		byte[] png = FichiersFictifs.image("png", 20, 20);
		// Largeur écrite dans l'en-tête (IHDR), avec sa somme de contrôle.
		ByteBuffer entete = ByteBuffer.wrap(png);
		entete.putInt(16, 8000).putInt(20, 7000);
		CRC32 somme = new CRC32();
		somme.update(png, 12, 17);
		entete.putInt(29, (int) somme.getValue());
		assertThat(refus("a.png", png)).isEqualTo(Refus.TROP_COMPLEXE);
	}

}
