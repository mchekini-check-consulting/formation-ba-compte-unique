-- CU-374 : taux d'usure de test (crédit à la consommation, epic CU-353), ADR-001 (un schéma par module) : schéma credit.

create schema if not exists credit;

-- Taux d'usure de test en vigueur (environnements de test uniquement) : au plus une ligne. Sans ligne, c'est le taux
-- officiel (app.credit.taux-usure-officiel) qui s'applique ; en preprod et prod, cette table n'est jamais lue.
create table credit.reglage_taux_usure (
    id         smallint primary key check (id = 1),
    -- taux annuel en pourcentage, par exemple 21.50
    taux_pct   numeric(5, 2)            not null,
    modifie_le timestamp with time zone not null
);
