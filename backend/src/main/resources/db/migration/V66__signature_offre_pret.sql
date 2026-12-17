-- CU-369 : acceptation et signature de l'offre de prêt par un code reçu par SMS (valable 5 minutes ; au 3e code
-- erroné, signature bloquée 30 minutes, comme les autres signatures). Seule l'empreinte du code est conservée, jamais
-- le code. Champs vides tant qu'aucun code n'a été demandé (et pour les offres existantes). Statut ACCEPTEE une fois
-- signée (acceptee_le).
alter table credit.offre_pret
    add column code_hache       varchar(100),
    add column code_envoye_le   timestamp with time zone,
    add column codes_faux       integer not null default 0,
    add column bloquee_jusqu_au timestamp with time zone,
    add column acceptee_le      timestamp with time zone;
