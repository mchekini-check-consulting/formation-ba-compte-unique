// CU-548, repris par le simulateur PER (CU-555) : mise en page commune des simulateurs. Recette AV du 17/12 : les
// colonnes passent l'une sous l'autre selon la place réelle (menu de l'espace compris), pas selon la largeur de l'écran ;
// minmax(0, …) et min-width: 0 empêchent un champ ou un tableau d'élargir la page (375 px, 1 100 px, 1 440 px).
export const STYLE_SIMULATEUR = `
  .simulateur { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; }
  .colonnes { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 400px), 1fr)); gap: 16px; align-items: start; }
  .colonnes > *, form > *, fieldset > *, .ligne > * { min-width: 0; }
  input:not([type="radio"]):not([type="checkbox"]), select { width: 100%; }
  .defilement { overflow-x: auto; }
  form, fieldset { display: grid; gap: 10px; }
  fieldset { border: 1px solid #e5eaf3; border-radius: 12px; padding: 12px 14px; margin: 0; }
  legend { font-weight: 800; padding: 0 4px; }
  label { display: grid; gap: 4px; font-weight: 700; }
  .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
  .ligne { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 150px), 1fr)); gap: 10px; }
  .aide, .mentions { font-size: 13px; color: #5d6887; margin: 0; }
  .atout { margin: 0; padding: 10px 14px; border-radius: 12px; background: #e7f8f3; color: #067647; font-weight: 700; }
  .capital { font-size: 34px; font-weight: 800; color: #0b2545; margin: 0; }
  /* Le libellé passe à la ligne plutôt que de pousser le montant hors de l'écran (375 px). */
  dl { display: grid; grid-template-columns: fit-content(60%) minmax(0, 1fr); gap: 6px 16px; margin: 0; }
  dt { font-weight: 700; } dd { margin: 0; overflow-wrap: anywhere; }
  table { border-collapse: collapse; font-size: 14px; } th, td { padding: 4px 10px; text-align: right; border-bottom: 1px solid #e5eaf3; }
  .info { padding: 10px 14px; border-radius: 12px; background: #eef6ff; margin: 0; }
  .alerte { padding: 10px 14px; border-radius: 12px; background: #fff4e5; color: #8a4b00; margin: 0; }
  .lien { background: none; border: 0; padding: 0; color: #0b2545; font-weight: 700; text-decoration: underline; cursor: pointer; justify-self: start; }
  .publique { display: block; }
  @media (max-width: 560px) {
    .simulateur.page { padding-left: 16px; padding-right: 16px; }
    .carte { padding: 16px; }
  }
`;
