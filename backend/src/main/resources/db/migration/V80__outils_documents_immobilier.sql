-- CU-619 (PO, 24/12/2026) : résultat du prochain contrôle antivirus simulé d'une cliente (VIRUS_TROUVE, INDISPONIBLE),
-- choisi sur /test/scenarios ; absent : aucun virus.
create table recette.scenario_antivirus (
    customer_id uuid primary key,
    resultat    varchar(20)              not null check (resultat in ('VIRUS_TROUVE', 'INDISPONIBLE')),
    choisi_le   timestamp with time zone not null
);
