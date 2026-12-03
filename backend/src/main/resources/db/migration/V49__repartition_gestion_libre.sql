-- GL-01 (CU-525) : répartir ses versements libres en gestion libre (PER et assurance vie), décisions PO du 03/12/2026.
-- Le module Gestion garde le minimum par support et la dernière répartition validée de chaque contrat ; le module
-- Versement garde la répartition de chaque versement. Les ordres restent dans le module Ordres (TECH-08) ; aucune
-- position n'est modifiée ici.

-- Minimum par support d'une répartition (paramètre modifiable, page /test/parametres), une seule ligne.
create table gestion.parametre_gestion_libre (
    id                        smallint primary key check (id = 1),
    minimum_par_support       numeric(15, 2)           not null check (minimum_par_support >= 0),
    -- « Revenir aux valeurs par défaut » (CU-467)
    defaut_minimum_par_support numeric(15, 2)          not null,
    modifie_le                timestamp with time zone not null
);

insert into gestion.parametre_gestion_libre (id, minimum_par_support, defaut_minimum_par_support, modifie_le)
values (1, 50.00, 50.00, now());

-- Dernière répartition validée d'un contrat en gestion libre : remplacée à la signature d'un versement fait avec
-- « Nouvelle répartition » ; « Selon ma répartition actuelle » la relit sans la changer.
create table gestion.repartition_libre (
    numero_contrat varchar(40)              not null,
    rang           int                      not null,
    code_support   varchar(12)              not null,
    part_pct       numeric(5, 2)            not null check (part_pct > 0 and part_pct <= 100),
    validee_le     timestamp with time zone not null,
    primary key (numero_contrat, rang),
    unique (numero_contrat, code_support)
);

-- Choix de la cliente pour ce versement : FONDS_EUROS (par défaut, aucune répartition validée), ACTUELLE (« Selon ma
-- répartition actuelle ») ou NOUVELLE ; vide en gestion pilotée ou sous mandat, et pour les versements d'avant GL-01.
alter table versement.versement_libre add column choix_repartition varchar(12)
    check (choix_repartition in ('FONDS_EUROS', 'ACTUELLE', 'NOUVELLE'));

-- Part de chaque ligne en % (gestion libre) ; vide en gestion pilotée ou sous mandat.
alter table versement.ligne_versement add column part_pct numeric(5, 2);
