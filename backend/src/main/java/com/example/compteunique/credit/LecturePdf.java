package com.example.compteunique.credit;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.filter.DecodeResult;
import org.apache.pdfbox.filter.Filter;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.io.RandomAccessReadView;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import com.example.compteunique.credit.DocumentRefuse.Refus;

/**
 * CU-604 : ouvre un PDF et parcourt ses pages, sans les dessiner, avec une limite de temps et de mémoire. PDFBox n'en a pas : un
 * petit PDF piégé peut se décompresser en plusieurs Go. Ses filtres de décompression sont donc remplacés ici, pour toute
 * l'application (seul usage de PDFBox), par les mêmes avec un compteur.
 */
final class LecturePdf {

	private static final ThreadLocal<Budget> BUDGET = new ThreadLocal<>();
	/** Les filtres d'images ne servent jamais à lire la structure d'un PDF : refusés. */
	private static final List<COSName> FILTRES = List.of(COSName.FLATE_DECODE, COSName.FLATE_DECODE_ABBREVIATION,
			COSName.LZW_DECODE, COSName.LZW_DECODE_ABBREVIATION, COSName.ASCII85_DECODE, COSName.ASCII85_DECODE_ABBREVIATION,
			COSName.ASCII_HEX_DECODE, COSName.ASCII_HEX_DECODE_ABBREVIATION, COSName.RUN_LENGTH_DECODE,
			COSName.RUN_LENGTH_DECODE_ABBREVIATION, COSName.CRYPT);

	static {
		borner();
	}

	private LecturePdf() {
	}

	@SuppressWarnings({ "unchecked", "PMD.AvoidAccessibilityAlteration" }) // PDFBox n'offre aucun autre moyen de limiter la décompression
	private static void borner() {
		try {
			Field champ = FilterFactory.class.getDeclaredField("filters");
			champ.setAccessible(true);
			((Map<COSName, Filter>) champ.get(FilterFactory.INSTANCE))
					.replaceAll((nom, filtre) -> new FiltreBorne(FILTRES.contains(nom) ? filtre : null));
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("PDFBox a changé : la limite de mémoire des PDF est à revoir", e);
		}
	}

	/** Refus à donner ; null si le PDF s'ouvre sans mot de passe et que toutes ses pages sont présentes. */
	static Refus controler(byte[] contenu, long millisecondesMax, long octetsMax) {
		Budget budget = new Budget(System.nanoTime() + millisecondesMax * 1_000_000, octetsMax);
		BUDGET.set(budget);
		try (PDDocument pdf = Loader.loadPDF(new Source(contenu, budget))) {
			int pages = 0;
			for (PDPage page : pdf.getPages()) {
				budget.compter(0);
				page.getCOSObject();
				pages++;
			}
			return budget.depasse ? Refus.TROP_COMPLEXE : pages > 0 && pages == pdf.getNumberOfPages() ? null : Refus.ABIME;
		} catch (InvalidPasswordException e) {
			return Refus.MOT_DE_PASSE;
		} catch (OutOfMemoryError | StackOverflowError e) {
			// Une seule réservation démesurée, refusée par la JVM : la mémoire de l'application n'est pas touchée.
			return Refus.TROP_COMPLEXE;
		} catch (IOException | RuntimeException e) {
			// PDFBox avale parfois l'erreur du compteur et en lève une autre.
			return budget.depasse ? Refus.TROP_COMPLEXE : Refus.ABIME;
		} finally {
			BUDGET.remove();
		}
	}

	private static final class Budget {

		private final long fin;
		private long octets;
		private boolean depasse;

		Budget(long fin, long octets) {
			this.fin = fin;
			this.octets = octets;
		}

		void compter(long lus) throws IOException {
			octets -= lus;
			depasse |= octets < 0 || System.nanoTime() - fin > 0;
			if (depasse) {
				throw new IOException("limite de lecture dépassée");
			}
		}

	}

	/** Le fichier déposé : l'heure est vérifiée régulièrement pendant la lecture. */
	private static final class Source extends RandomAccessReadBuffer {

		private static final int PAS = 4096;

		private final byte[] fichier;
		private final Budget limite;
		private int lectures;

		Source(byte[] fichier, Budget limite) {
			super(fichier);
			this.fichier = fichier;
			this.limite = limite;
		}

		@Override
		public int read() throws IOException {
			verifier();
			return super.read();
		}

		@Override
		public int read(byte[] b, int debut, int longueur) throws IOException {
			verifier();
			return super.read(b, debut, longueur);
		}

		private void verifier() throws IOException {
			if (++lectures % PAS == 0) {
				limite.compter(0);
			}
		}

		@Override
		public RandomAccessReadView createView(long debut, long longueur) {
			return new RandomAccessReadView(new Source(fichier, limite), debut, longueur, true);
		}

	}

	private static final class FiltreBorne extends Filter {

		private final Filter filtre;

		FiltreBorne(Filter filtre) {
			this.filtre = filtre;
		}

		@Override
		public DecodeResult decode(InputStream entree, OutputStream sortie, COSDictionary parametres, int index)
				throws IOException {
			Budget budget = BUDGET.get();
			if (filtre == null || budget == null) {
				throw new IOException("filtre non accepté");
			}
			return filtre.decode(entree, new FilterOutputStream(sortie) {
				@Override
				public void write(int octet) throws IOException {
					budget.compter(1);
					out.write(octet);
				}

				@Override
				public void write(byte[] b, int debut, int longueur) throws IOException {
					budget.compter(longueur);
					out.write(b, debut, longueur);
				}
			}, parametres, index);
		}

		@Override
		protected void encode(InputStream entree, OutputStream sortie, COSDictionary parametres) throws IOException {
			filtre.encode(entree, sortie, parametres, 0);
		}

	}

}
