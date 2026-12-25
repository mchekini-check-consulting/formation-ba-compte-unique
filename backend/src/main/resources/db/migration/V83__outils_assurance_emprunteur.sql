-- CU-619 partie 2 (PO, 25/12/2026) : prochaine réponse simulée de l'assureur à une cliente, choisie sur /test/scenarios ;
-- absente : acceptée. Aucune donnée de santé.
create table recette.scenario_assureur (
    customer_id   uuid primary key,
    reponse       varchar(20)              not null check (reponse in ('AVEC_CONDITIONS', 'REFUSEE', 'EN_ATTENTE', 'INDISPONIBLE')),
    nouveau_tarif numeric(5, 2) check (nouveau_tarif > 0),
    choisi_le     timestamp with time zone not null,
    check ((reponse = 'AVEC_CONDITIONS') = (nouveau_tarif is not null))
);
