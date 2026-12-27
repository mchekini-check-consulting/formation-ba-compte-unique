package com.example.compteunique.credit;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.DeflaterOutputStream;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;

/** CU-604 : fichiers fictifs, fabriqués par les tests. */
public final class FichiersFictifs {

	private FichiersFictifs() {
	}

	/** motDePasse : demandé à l'ouverture ; vide : seulement l'impression et la modification limitées ; null : aucun. */
	static byte[] pdf(int pages, String motDePasse, CompressParameters compression) {
		try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream sortie = new ByteArrayOutputStream()) {
			for (int i = 0; i < pages; i++) {
				pdf.addPage(new PDPage());
			}
			if (motDePasse != null) {
				AccessPermission limites = new AccessPermission();
				limites.setCanPrint(false);
				limites.setCanModify(false);
				StandardProtectionPolicy protection = new StandardProtectionPolicy("proprietaire-fictif", motDePasse, limites);
				protection.setEncryptionKeyLength(256);
				pdf.protect(protection);
			}
			pdf.save(sortie, compression);
			return sortie.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public static byte[] pdf() {
		return pdf(1, null, CompressParameters.DEFAULT_COMPRESSION);
	}

	/** PDF valable d'exactement cette taille : un commentaire est ajouté au début. */
	static byte[] pdfDe(int taille) {
		byte[] fin = pdf();
		byte[] complet = new byte[taille];
		Arrays.fill(complet, (byte) ' ');
		byte[] debut = "%PDF-1.7\n%".getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(debut, 0, complet, 0, debut.length);
		int ou = taille - fin.length;
		complet[ou - 1] = '\n';
		System.arraycopy(fin, 0, complet, ou, fin.length);
		return complet;
	}

	/** Quelques Ko qui se décompressent en megaoctets. */
	static byte[] pdfPiege(int megaoctets) {
		try (ByteArrayOutputStream flux = new ByteArrayOutputStream(); ByteArrayOutputStream pdf = new ByteArrayOutputStream()) {
			try (OutputStream compresse = new DeflaterOutputStream(flux)) {
				compresse.write("2 0 3 40 <</Type/Catalog/Pages 3 0 R>>           <</Type/Pages/Kids[]/Count 0>>"
						.getBytes(StandardCharsets.US_ASCII));
				byte[] vide = new byte[1024 * 1024];
				Arrays.fill(vide, (byte) ' ');
				for (int i = 0; i < megaoctets; i++) {
					compresse.write(vide);
				}
			}
			pdf.write(("%PDF-1.5\n1 0 obj\n<</Type/ObjStm/N 2/First 9/Filter/FlateDecode/Length " + flux.size()
					+ ">>\nstream\n").getBytes(StandardCharsets.US_ASCII));
			flux.writeTo(pdf);
			pdf.write("\nendstream\nendobj\ntrailer\n<</Root 2 0 R/Size 4>>\nstartxref\n0\n%%EOF\n"
					.getBytes(StandardCharsets.US_ASCII));
			return pdf.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static byte[] image(String format, int largeur, int hauteur) {
		BufferedImage image = new BufferedImage(largeur, hauteur, BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < largeur; x++) {
			for (int y = 0; y < hauteur; y++) {
				image.setRGB(x, y, x * 7919 ^ y * 104729);
			}
		}
		try (ByteArrayOutputStream sortie = new ByteArrayOutputStream()) {
			ImageIO.write(image, format, sortie);
			return sortie.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
