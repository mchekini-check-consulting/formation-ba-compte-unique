-- AV-08 (CU-339) et PER-12 (CU-319) : arbitrage demandé par la cliente (BA, 21/12/2026).
-- Module Arbitrage : une ligne par demande, avec l'identifiant de l'ordre ARBITRAGE passé au module Ordres. Statut,
-- motif de rejet et montant réel restent lus dans l'ordre (ordres.ordre) : jamais recopiés ici. Sert aussi à
-- distinguer les arbitrages de la cliente de ceux d'un rééquilibrage (gestion.reequilibrage_ordre).

create schema if not exists arbitrage;

create table arbitrage.demande_arbitrage (
    -- identifiant de l'ordre, créé par l'écran à la validation : un double envoi ne crée pas de seconde demande
    ordre_id         uuid primary key,
    numero_contrat   varchar(30)              not null,
    -- AV ou PER
    produit          varchar(10)              not null,
    support_depart   varchar(12)              not null,
    support_arrivee  varchar(12)              not null,
    -- montant saisi ; vide quand la cliente a choisi « Tout arbitrer »
    montant_demande  numeric(15, 2) check (montant_demande > 0),
    totalite         boolean                  not null,
    -- montant affiché au récapitulatif (estimation si une unité de compte est vendue)
    montant_estime   numeric(15, 2)           not null check (montant_estime > 0),
    -- date et heure métier de la demande
    demande_le       timestamp with time zone not null,
    check (totalite or montant_demande is not null)
);

create index demande_arbitrage_contrat on arbitrage.demande_arbitrage (numero_contrat);
