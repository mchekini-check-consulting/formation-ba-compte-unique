import { afterEach, describe, expect, it, vi } from 'vitest';
import { DOUTEUX } from './avis-imposition';
import {
  Bibliotheques,
  CONFIANCE_MIN,
  ECHELLE_OCR,
  MotOcr,
  PAGES_OCR,
  PAGES_TEXTE,
  adresse,
  ligneOcr,
  lignesDePage,
  lireAvis,
  pretraiter,
} from './lecture-avis';

// CU-545 (PER-26) : lecture dans le navigateur, avec des doublures de PDF.js et de Tesseract.js (aucun réseau).

const morceau = (str: string, x: number, y: number, width = 50) => ({ str, transform: [1, 0, 0, 1, x, y], width });
/** Mot lu par l'OCR : texte, confiance, début et fin (pixels), hauteur 30 px. */
const mot = (texte: string, confiance = 96, x0 = 0, x1 = x0 + 10 * texte.length): MotOcr => ({ texte, confiance, x0, x1, hauteur: 30 });
/** Texte d'une page lu par la doublure d'OCR : une ligne par ligne de texte, mots sûrs et proches. */
const motsDe = (page: string): MotOcr[][] =>
  page.split('\n').map((ligne) => ligne.split(' ').map((m, i) => mot(m, 96, i * 100, i * 100 + 90)));

/** Document doublure : texte par page (vide = page image), pages rendues et pages lues par l'OCR comptées. */
function pdfDoublure(pages: string[][], ocr: string[] = []) {
  const suivi = { rendues: 0, lues: 0, fermee: false, arretee: false, progression: [] as number[] };
  const libs: Bibliotheques = {
    async ouvrirPdf() {
      return {
        numPages: pages.length,
        getPage: async (n) => ({
          getTextContent: async () => ({ items: pages[n - 1].map((t, i) => morceau(t, 40, 800 - i * 18)) }),
          getViewport: ({ scale }) => ({ width: 595 * scale, height: 842 * scale }),
          render: () => {
            suivi.rendues++;
            return { promise: Promise.resolve() };
          },
        }),
        fermer: async () => {
          suivi.fermee = true;
        },
      };
    },
    async creerOcr(progression) {
      return {
        async lire(image) {
          expect(image.width).toBe(595 * ECHELLE_OCR);
          progression(0.5);
          return motsDe(ocr[suivi.lues++] ?? '');
        },
        async arreter() {
          suivi.arretee = true;
        },
      };
    },
  };
  return { libs, suivi };
}

const fichier = () => new File(['%PDF-1.7'], 'avis.pdf', { type: 'application/pdf' });

describe('CU-545 lecture de l’avis', () => {
  afterEach(() => vi.restoreAllMocks());

  it('PDF avec texte : lignes des premières pages, méthode TEXTE, sans OCR', async () => {
    const pages = Array.from({ length: 6 }, (_, i) => [`Page ${i + 1} : avis d’impôt sur le revenu, texte assez long pour être lu`]);
    const { libs, suivi } = pdfDoublure(pages);
    const lecture = await lireAvis(fichier(), (p) => suivi.progression.push(p), libs);
    expect(lecture.methode).toBe('TEXTE');
    expect(lecture.lignes.length).toBe(PAGES_TEXTE);
    expect(suivi).toMatchObject({ rendues: 0, lues: 0, fermee: true, progression: [] });
  });

  it('PDF image (scan) : OCR des premières pages seulement, avec progression de 0 à 1, moteur arrêté', async () => {
    const { libs, suivi } = pdfDoublure([[], [], [], []], ['AVIS D’IMPOT 2026\nRevenu net imposable 27 500', 'page 2']);
    const lecture = await lireAvis(fichier(), (p) => suivi.progression.push(p), libs);
    expect(lecture).toEqual({ methode: 'OCR', lignes: ['AVIS D’IMPOT 2026', 'Revenu net imposable 27 500', 'page 2'] });
    expect(suivi.rendues).toBe(PAGES_OCR);
    expect(suivi.lues).toBe(PAGES_OCR);
    expect(suivi.progression).toEqual([0, 0.25, 0.75, 1]);
    expect(suivi).toMatchObject({ fermee: true, arretee: true });
  });

  it('une erreur de lecture ferme le document et arrête le moteur', async () => {
    const { libs, suivi } = pdfDoublure([[]]);
    libs.creerOcr = async () => ({
      lire: async () => {
        throw new Error('illisible');
      },
      arreter: async () => {
        suivi.arretee = true;
      },
    });
    await expect(lireAvis(fichier(), () => undefined, libs)).rejects.toThrow('illisible');
    expect(suivi).toMatchObject({ fermee: true, arretee: true });
  });

  it('lignes d’une page : même hauteur = même ligne, de gauche à droite, colonnes éloignées séparées par |', () => {
    const lignes = lignesDePage([
      morceau('4 390 €', 470, 380, 30),
      morceau('PLAFOND POUR LES COTISATIONS VERSÉES EN 2026', 40, 380, 250),
      morceau('6 180 €', 360, 380.6, 30),
      morceau(' ', 300, 380, 2),
      morceau('Revenu', 40, 400, 30),
      morceau('net imposable', 75, 400, 60),
      { autre: 'objet sans texte' },
    ]);
    expect(lignes).toEqual(['Revenu net imposable', 'PLAFOND POUR LES COTISATIONS VERSÉES EN 2026 | 6 180 € | 4 390 €']);
  });

  it('OCR : page rendue en x3, passée en niveaux de gris avec contraste renforcé avant la lecture', async () => {
    const pixels = new Uint8ClampedArray([255, 0, 0, 255, 200, 200, 200, 255]);
    const image = { data: pixels };
    const contexte = { getImageData: vi.fn(() => image), putImageData: vi.fn() };
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(contexte as unknown as CanvasRenderingContext2D);
    const { libs } = pdfDoublure([[]], ["AVIS D'IMPOT 2026"]);
    await lireAvis(fichier(), () => undefined, libs);
    expect(contexte.getImageData).toHaveBeenCalledWith(0, 0, 595 * ECHELLE_OCR, 842 * ECHELLE_OCR);
    expect(contexte.putImageData).toHaveBeenCalledWith(image, 0, 0);
    expect([...pixels]).toEqual([56, 56, 56, 255, 229, 229, 229, 255]);
  });

  it('pré-traitement : gris moyen inchangé, noir et blanc bornés', () => {
    const pixels = new Uint8ClampedArray([128, 128, 128, 255, 0, 0, 0, 255, 255, 255, 255, 0]);
    pretraiter(pixels);
    expect([...pixels]).toEqual([128, 128, 128, 255, 0, 0, 0, 255, 255, 255, 255, 0]);
  });

  it('ligne OCR : un mot chiffré sous le seuil de confiance (80) est marqué douteux ; colonnes éloignées séparées par |', () => {
    expect(CONFIANCE_MIN).toBe(80);
    expect(ligneOcr([mot('500', 94, 300), mot('Revenu', 96, 0), mot('27', 79, 250), mot('imposable', 40, 80), mot(' ', 0, 400)]))
      .toBe(`Revenu imposable | 27${DOUTEUX} 500`);
    expect(ligneOcr([mot('2026', 80, 0), mot('3950€', 49, 300)])).toBe(`2026 | 3950€${DOUTEUX}`);
    expect(ligneOcr([])).toBe('');
  });

  it('les fichiers de lecture sont servis par l’application (même origine que la page)', () => {
    expect(adresse('ocr/lang')).toBe(new URL('ocr/lang', window.document.baseURI).href);
    expect(new URL(adresse('pdfjs/pdf.worker.min.mjs')).origin).toBe(window.location.origin);
  });
});
