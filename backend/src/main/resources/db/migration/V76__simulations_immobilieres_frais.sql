-- CU-590 (CRE-17) : détail des frais et garantie choisie, gardés avec la simulation d'une cliente connectée. Vides pour
-- les simulations d'avant (frais_achat reste le total, frais_garantie le coût de la garantie choisie) et pour celles que
-- l'ancienne version de l'application enregistre pendant un déploiement. La réponse sur le premier achat n'est pas gardée.
alter table credit.simulation_immobiliere
    add column frais_agence          numeric(12, 2),
    add column frais_notaire         numeric(12, 2),
    add column frais_notaire_origine varchar(10) check (frais_notaire_origine in ('ESTIMES', 'SAISIS')),
    -- logement ancien seulement
    add column departement           varchar(3),
    -- frais estimés seulement
    add column taux_taxes_pct        numeric(7, 5),
    add column garantie              varchar(20) check (garantie in ('CAUTION', 'HYPOTHEQUE'));
