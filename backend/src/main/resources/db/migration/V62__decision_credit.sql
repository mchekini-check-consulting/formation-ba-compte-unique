-- CU-367 : décision sur la demande de crédit, prise à la validation (choix BA du 15/12/2026). Taux d'endettement =
-- (loyer ou crédit immobilier + crédits en cours + nouvelle mensualité) / revenus nets ; accepté jusqu'au seuil inclus
-- (paramètre, 35 %), sauf incident de paiement à la Banque de France. Les montants retenus sont gardés pour
-- l'explication écrite d'un refus. Champs vides tant que la décision n'est pas prise (demandes existantes, Banque de
-- France indisponible) et pour un refus « Montant hors cadre ».
alter table credit.demande_credit
    add column revenus_nets            numeric(12, 2),
    add column loyer_ou_credit_immo    numeric(12, 2),
    add column credits_en_cours        numeric(12, 2),
    add column mensualite              numeric(12, 2),
    add column taux_endettement        numeric(9, 2),
    add column seuil_endettement       numeric(5, 2),
    add column banque_de_france        varchar(30),
    add column decidee_le              timestamp with time zone,
    add column explication_demandee_le timestamp with time zone;
