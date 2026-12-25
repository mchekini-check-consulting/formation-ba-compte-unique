-- CU-605 : plan de financement d'un dossier de prêt immobilier, validé par le PO le 25/12/2026. Tout suit l'effacement du
-- dossier. Les choix en cours sont dans le dossier ; un seul plan validé par dossier, remplacé à la validation suivante.
alter table credit.dossier_immobilier
    -- début de remboursement décalé, 0 : aucun
    add column decalage_mois integer not null default 0 check (decalage_mois in (0, 6, 12, 18, 24)),
    add column jour_prelevement integer check (jour_prelevement in (5, 10, 15));

create table credit.plan_financement (
    dossier_id          bigint                   primary key references credit.dossier_immobilier (id) on delete cascade,
    valide_le           timestamp with time zone not null,
    nature_bien         varchar(20)              not null,
    usage_bien          varchar(30)              not null,
    prix                numeric(12, 2)           not null,
    travaux             numeric(12, 2)           not null,
    frais_agence        numeric(12, 2)           not null,
    frais_notaire       numeric(12, 2)           not null,
    apport              numeric(12, 2)           not null,
    montant             numeric(12, 2)           not null,
    duree_ans           integer                  not null,
    decalage_mois       integer                  not null,
    jour_prelevement    integer                  not null,
    -- vide sans décalage
    mensualite_pendant  numeric(12, 2),
    mensualite          numeric(12, 2)           not null,
    cout_total          numeric(12, 2)           not null,
    taeg_pct            numeric(5, 2)            not null,
    -- taux et frais utilisés pour ce plan
    taux_nominal_pct    numeric(5, 2)            not null,
    taux_assurance_pct  numeric(5, 2)            not null,
    garantie_pct        numeric(5, 2)            not null,
    frais_dossier       numeric(12, 2)           not null,
    frais_garantie      numeric(12, 2)           not null,
    taux_usure_pct      numeric(5, 2)            not null,
    check ((decalage_mois = 0) = (mensualite_pendant is null))
);
