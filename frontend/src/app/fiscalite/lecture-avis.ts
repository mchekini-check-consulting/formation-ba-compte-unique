import type { Methode } from './avis-imposition';

// CU-545 (PER-26) : lecture de l'avis 100 % dans le navigateur. Texte du PDF avec pdfjs-dist ; sans couche texte (scan),
// OCR avec Tesseract.js (modèle « fra »), page par page après rendu sur un <canvas>. Tous les fichiers (worker PDF.js,
// moteur Tesseract, modèle fra) sont servis par l'application (angular.json, dossiers pdfjs/ et ocr/) : aucun CDN.
// Le moteur OCR n'est chargé que si l'OCR est nécessaire. Le PDF n'est jamais envoyé ; rien n'est écrit dans la console
// ni dans le stockage du navigateur (cacheMethod « none » : le modèle n'est pas gardé non plus).

/** Pages lues en texte, puis en OCR (l'avis tient sur ses premières pages). */
export const PAGES_TEXTE = 4;
export const PAGES_OCR = 2;
/** En dessous de ce nombre de caractères, le PDF est une image (scan). */
const TEXTE_MIN = 40;
/** Écart horizontal (points PDF) au-delà duquel deux morceaux d'une ligne sont deux colonnes. */
const ECART_COLONNE = 15;

export interface Lecture {
  lignes: string[];
  methode: Methode;
}

/** Un morceau de texte d'une page PDF (pdfjs) : texte, position et largeur. */
export interface Morceau {
  str: string;
  transform: number[];
  width: number;
}

interface PagePdf {
  getTextContent(): Promise<{ items: unknown[] }>;
  getViewport(o: { scale: number }): { width: number; height: number };
  render(o: { canvas: HTMLCanvasElement; viewport: unknown }): { promise: Promise<void> };
}

interface DocumentPdf {
  numPages: number;
  getPage(n: number): Promise<PagePdf>;
  /** Libère le document et son worker. */
  fermer(): Promise<void>;
}

/** Ce dont la lecture a besoin de pdfjs-dist et de Tesseract.js (remplacés par des doublures dans les tests). */
export interface Bibliotheques {
  ouvrirPdf(data: Uint8Array): Promise<DocumentPdf>;
  creerOcr(progression: (p: number) => void): Promise<{ lire(image: HTMLCanvasElement): Promise<string>; arreter(): Promise<unknown> }>;
}

/** Adresse d'un fichier servi par l'application (même origine que la page). */
export function adresse(chemin: string): string {
  return new URL(chemin, document.baseURI).href;
}

/* v8 ignore start -- chargement réel des bibliothèques : vérifié par les tests de bout en bout (navigateur). */
export const BIBLIOTHEQUES: Bibliotheques = {
  async ouvrirPdf(data) {
    const pdfjs = await import('pdfjs-dist');
    pdfjs.GlobalWorkerOptions.workerSrc = adresse('pdfjs/pdf.worker.min.mjs');
    const tache = pdfjs.getDocument({ data, wasmUrl: adresse('pdfjs/wasm/'), verbosity: 0 });
    const doc = await tache.promise;
    return {
      numPages: doc.numPages,
      getPage: (n) => doc.getPage(n) as unknown as Promise<PagePdf>,
      fermer: () => tache.destroy(),
    };
  },
  async creerOcr(progression) {
    // tesseract.js est un module CommonJS : selon la construction, ses fonctions sont exposées directement ou sous
    // « default » (cas d'une installation neuve, comme en CI). Mode LSTM seul = 1 (OEM.LSTM_ONLY), sans dépendre de l'enum.
    const module = await import('tesseract.js');
    const createWorker = module.createWorker ?? module.default.createWorker;
    const worker = await createWorker('fra', 1, {
      workerPath: adresse('ocr/worker.min.js'),
      corePath: adresse('ocr/core'),
      langPath: adresse('ocr/lang'),
      workerBlobURL: false,
      cacheMethod: 'none',
      gzip: true,
      logger: (m: { status: string; progress: number }) => {
        if (m.status === 'recognizing text') {
          progression(m.progress);
        }
      },
    });
    return {
      lire: async (image: HTMLCanvasElement) => (await worker.recognize(image)).data.text,
      arreter: () => worker.terminate(),
    };
  },
};
/* v8 ignore stop */

/**
 * Reconstitue les lignes d'une page à partir des morceaux de texte : même hauteur = même ligne, de gauche à droite ;
 * deux colonnes éloignées sont séparées par « | » (montants des déclarants 1 et 2).
 */
export function lignesDePage(items: unknown[]): string[] {
  const morceaux = items.filter((i): i is Morceau => typeof (i as Morceau).str === 'string' && (i as Morceau).str.trim() !== '');
  const parLigne = new Map<number, Morceau[]>();
  for (const m of morceaux) {
    const y = Math.round(m.transform[5] / 3);
    parLigne.set(y, [...(parLigne.get(y) ?? []), m]);
  }
  return [...parLigne.entries()]
    .sort(([a], [b]) => b - a)
    .map(([, ms]) => {
      const tries = ms.sort((a, b) => a.transform[4] - b.transform[4]);
      return tries.reduce((ligne, m, i) => {
        if (i === 0) return m.str.trim();
        const avant = tries[i - 1];
        const ecart = m.transform[4] - (avant.transform[4] + avant.width);
        return `${ligne}${ecart > ECART_COLONNE ? ' | ' : ' '}${m.str.trim()}`;
      }, '');
    });
}

/**
 * Lit l'avis : texte des premières pages ; s'il n'y en a pas (scan), OCR des PAGES_OCR premières pages, avec la
 * progression (0 à 1). Le texte reste en mémoire : la cliente n'en voit que les valeurs trouvées.
 */
export async function lireAvis(fichier: File, progression: (p: number) => void, libs: Bibliotheques = BIBLIOTHEQUES): Promise<Lecture> {
  const doc = await libs.ouvrirPdf(new Uint8Array(await fichier.arrayBuffer()));
  try {
    const lignes: string[] = [];
    for (let n = 1; n <= Math.min(doc.numPages, PAGES_TEXTE); n++) {
      lignes.push(...lignesDePage((await (await doc.getPage(n)).getTextContent()).items));
    }
    if (lignes.join('').replace(/\s/g, '').length >= TEXTE_MIN) {
      return { lignes, methode: 'TEXTE' };
    }
    return { lignes: await ocr(doc, progression, libs), methode: 'OCR' };
  } finally {
    await doc.fermer();
  }
}

async function ocr(doc: DocumentPdf, progression: (p: number) => void, libs: Bibliotheques): Promise<string[]> {
  const pages = Math.min(doc.numPages, PAGES_OCR);
  let page = 0;
  progression(0);
  const moteur = await libs.creerOcr((p) => progression((page + p) / pages));
  const canvas = document.createElement('canvas');
  try {
    const lignes: string[] = [];
    for (page = 0; page < pages; page++) {
      const pdfPage = await doc.getPage(page + 1);
      const vue = pdfPage.getViewport({ scale: 2 });
      canvas.width = Math.ceil(vue.width);
      canvas.height = Math.ceil(vue.height);
      await pdfPage.render({ canvas, viewport: vue }).promise;
      lignes.push(...(await moteur.lire(canvas)).split('\n'));
    }
    progression(1);
    return lignes;
  } finally {
    canvas.width = 0;
    canvas.height = 0;
    await moteur.arreter();
  }
}
