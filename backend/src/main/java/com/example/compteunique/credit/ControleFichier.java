package com.example.compteunique.credit;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.event.IIOReadWarningListener;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.stereotype.Component;

import com.example.compteunique.credit.DocumentRefuse.Refus;
import com.example.compteunique.credit.FichierDocument.Format;

/** CU-604 : le fichier est bien un PDF, un PNG ou un JPEG lisible, d'après son contenu et pas seulement son nom. */
@Component
class ControleFichier {

	static final int TAILLE_MAX = 10 * 1024 * 1024;
	static final long PDF_MILLISECONDES = 10_000;
	static final long PDF_OCTETS = 100L * 1024 * 1024;
	/** Photo de 50 millions de pixels au plus : au-delà, trop de mémoire pour la vérifier. */
	private static final long PIXELS_MAX = 50_000_000;
	private static final int PIXELS_LUS = 1_000_000;
	private static final int DEBUT_PDF = 1024;
	private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' };
	private static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF };
	private static final Set<String> EXTENSIONS = Set.of("pdf", "png", "jpg", "jpeg");

	/** Un contrôle à la fois : la mémoire utilisée reste celle d'un seul fichier. */
	synchronized Format controler(String nom, byte[] contenu) {
		exiger(contenu.length > 0, Refus.VIDE);
		exiger(contenu.length <= TAILLE_MAX, Refus.TROP_LOURD);
		exiger(EXTENSIONS.contains(nom.substring(nom.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)), Refus.FORMAT);
		if (commencePar(contenu, PNG)) {
			controlerImage(contenu, "png");
			return Format.PNG;
		}
		if (commencePar(contenu, JPEG)) {
			controlerImage(contenu, "jpeg");
			return Format.JPEG;
		}
		exiger(texte(contenu, 0, DEBUT_PDF).contains("%PDF-"), Refus.FORMAT);
		// Sans cette marque de fin, le fichier est coupé ; PDFBox ouvrirait quand même ce qu'il en reste.
		exiger(texte(contenu, contenu.length - DEBUT_PDF, contenu.length).contains("%%EOF"), Refus.ABIME);
		Refus refus = LecturePdf.controler(contenu, PDF_MILLISECONDES, PDF_OCTETS);
		exiger(refus == null, refus);
		return Format.PDF;
	}

	/** L'image est lue en entier, mais réduite : une image coupée ou abîmée est refusée. */
	private static void controlerImage(byte[] contenu, String format) {
		ImageReader lecteur = ImageIO.getImageReadersByFormatName(format).next();
		AtomicBoolean coupee = new AtomicBoolean();
		lecteur.addIIOReadWarningListener((IIOReadWarningListener) (source, message) -> {
			if (message.contains("Missing EOI")) {
				coupee.set(true);
			}
		});
		try (ImageInputStream entree = new MemoryCacheImageInputStream(new ByteArrayInputStream(contenu))) {
			lecteur.setInput(entree, true, true);
			long pixels = (long) lecteur.getWidth(0) * lecteur.getHeight(0);
			exiger(pixels <= PIXELS_MAX, Refus.TROP_COMPLEXE);
			int pas = (int) Math.ceil(Math.sqrt((double) pixels / PIXELS_LUS));
			ImageReadParam reduite = lecteur.getDefaultReadParam();
			reduite.setSourceSubsampling(pas, pas, 0, 0);
			if (lecteur.canReadRaster()) {
				// JPEG : lu sans convertir les couleurs, pour accepter aussi un scan en CMJN.
				lecteur.readRaster(0, reduite);
			} else {
				lecteur.read(0, reduite);
			}
		} catch (IOException | IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
			throw new DocumentRefuse(Refus.ABIME);
		} finally {
			lecteur.dispose();
		}
		exiger(!coupee.get(), Refus.ABIME);
	}

	private static void exiger(boolean valide, Refus sinon) {
		if (!valide) {
			throw new DocumentRefuse(sinon);
		}
	}

	private static boolean commencePar(byte[] contenu, byte[] debut) {
		return contenu.length >= debut.length && Arrays.equals(contenu, 0, debut.length, debut, 0, debut.length);
	}

	private static String texte(byte[] contenu, int debut, int fin) {
		int de = Math.max(0, debut);
		return new String(contenu, de, Math.min(contenu.length, fin) - de, StandardCharsets.ISO_8859_1);
	}

}
