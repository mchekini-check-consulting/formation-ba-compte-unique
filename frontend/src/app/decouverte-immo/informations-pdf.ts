import { PDFDocument, PDFFont, StandardFonts, rgb } from 'pdf-lib';
import { FicheAssurance } from '../fiche-assurance/bouton-fiche-assurance';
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

type Ecrire = (texte: string, police: 'normale' | 'grasse', taille: number, apres: number) => void;

/** PDF fabriqué dans le navigateur : en-tête de la banque, titre, contenu et numéros de page. */
async function documentPdf(titre: string, remplir: (ecrire: Ecrire) => void): Promise<Uint8Array<ArrayBuffer>> {
  const pdf = await PDFDocument.create();
  pdf.setTitle(titre);
  pdf.setLanguage('fr-FR');
  const polices = { normale: await pdf.embedFont(StandardFonts.Helvetica), grasse: await pdf.embedFont(StandardFonts.HelveticaBold) };
  let page = pdf.addPage(A4);
  let y = A4[1] - MARGE;
  const ecrire: Ecrire = (texte, police, taille, apres) => {
    for (const ligne of lignes(texte, polices[police], taille, A4[0] - 2 * MARGE)) {
      if (y < MARGE + 30) {
        page = pdf.addPage(A4);
        y = A4[1] - MARGE;
      }
      page.drawText(ligne, { x: MARGE, y, size: taille, font: polices[police], color: rgb(0.04, 0.15, 0.27) });
      y -= taille * 1.4;
    }
    y -= apres;
  };

  ecrire('Hi-Tech Bank', 'grasse', 12, 4);
  ecrire(titre, 'grasse', 18, 4);
  remplir(ecrire);
  const pages = pdf.getPages();
  pages.forEach((p, i) => p.drawText(`Page ${i + 1} sur ${pages.length}`, { x: MARGE, y: 28, size: 9, font: polices.normale }));
  return new Uint8Array(await pdf.save());
}

function ecrireParties(ecrire: Ecrire, parties: { titre: string; paragraphes: string[] }[]): void {
  for (const partie of parties) {
    ecrire(partie.titre, 'grasse', 12, 1);
    partie.paragraphes.forEach((p, i) => ecrire(p, 'normale', 10.5, i === partie.paragraphes.length - 1 ? 8 : 3));
  }
}

/** Les 12 informations de l'article R313-3, telles qu'affichées sur la page. */
export function creerPdf(contenu: DecouverteImmo): Promise<Uint8Array<ArrayBuffer>> {
  return documentPdf(TITRE_PDF, (ecrire) => {
    ecrire(`${versionDatee(contenu)} ${dateDeCreation(contenu)}`, 'normale', 10.5, 2);
    ecrire('Articles L313-6 et R313-3 du Code de la consommation.', 'normale', 9, 4);
    if (contenu.avertissement) {
      ecrire(contenu.avertissement, 'grasse', 11, 6);
    }
    ecrireParties(ecrire, contenu.informations);
    ecrire(contenu.engagement, 'grasse', 10.5, 0);
  });
}

/** CU-606 : fiche d'information sur l'assurance emprunteur. */
export function creerFiche(fiche: FicheAssurance): Promise<Uint8Array<ArrayBuffer>> {
  return documentPdf(fiche.titre, (ecrire) => {
    if (fiche.mention) {
      ecrire(fiche.mention, 'grasse', 11, 6);
    }
    ecrireParties(ecrire, fiche.parties);
  });
}
