import { PDFDocument, PDFFont, StandardFonts, rgb } from 'pdf-lib';
import { DecouverteImmo, dateDeCreation, versionDatee } from './decouverte-immo';

const A4: [number, number] = [595, 842];
const MARGE = 50;
export const TITRE_PDF = 'Informations générales sur le prêt immobilier';

/** Coupe aux espaces ordinaires : un montant (espaces insécables) reste sur une seule ligne. */
export function lignes(texte: string, police: Pick<PDFFont, 'widthOfTextAtSize'>, taille: number, largeur: number): string[] {
  const resultat: string[] = [];
  let ligne = '';
  for (const mot of texte.replace(/\u202f/g, '\u00a0').split(' ')) {
    const essai = ligne ? `${ligne} ${mot}` : mot;
    if (ligne && police.widthOfTextAtSize(essai, taille) > largeur) {
      resultat.push(ligne);
      ligne = mot;
    } else {
      ligne = essai;
    }
  }
  return [...resultat, ligne];
}

/** Les 12 informations de l'article R313-3, telles qu'affichées sur la page. Fabriqué dans le navigateur. */
export async function creerPdf(contenu: DecouverteImmo): Promise<Uint8Array<ArrayBuffer>> {
  const pdf = await PDFDocument.create();
  pdf.setTitle(TITRE_PDF);
  pdf.setLanguage('fr-FR');
  const [normale, grasse] = [await pdf.embedFont(StandardFonts.Helvetica), await pdf.embedFont(StandardFonts.HelveticaBold)];
  let page = pdf.addPage(A4);
  let y = A4[1] - MARGE;
  const ecrire = (texte: string, police: PDFFont, taille: number, apres: number) => {
    for (const ligne of lignes(texte, police, taille, A4[0] - 2 * MARGE)) {
      if (y < MARGE + 30) {
        page = pdf.addPage(A4);
        y = A4[1] - MARGE;
      }
      page.drawText(ligne, { x: MARGE, y, size: taille, font: police, color: rgb(0.04, 0.15, 0.27) });
      y -= taille * 1.4;
    }
    y -= apres;
  };

  ecrire('Hi-Tech Bank', grasse, 12, 4);
  ecrire(TITRE_PDF, grasse, 18, 4);
  ecrire(`${versionDatee(contenu)} ${dateDeCreation(contenu)}`, normale, 10.5, 2);
  ecrire('Articles L313-6 et R313-3 du Code de la consommation.', normale, 9, 4);
  if (contenu.avertissement) {
    ecrire(contenu.avertissement, grasse, 11, 6);
  }
  for (const info of contenu.informations) {
    ecrire(info.titre, grasse, 12, 1);
    info.paragraphes.forEach((p) => ecrire(p, normale, 10.5, 3));
    y -= 5;
  }
  ecrire(contenu.engagement, grasse, 10.5, 0);
  const pages = pdf.getPages();
  pages.forEach((p, i) => p.drawText(`Page ${i + 1} sur ${pages.length}`, { x: MARGE, y: 28, size: 9, font: normale }));
  return new Uint8Array(await pdf.save());
}
