-- CU-544 (GP-01) : part de fonds en euros de la gestion pilotée par profil, identique au PER (tous horizons) et en
-- assurance vie : Prudent 75 %, Équilibré 50 %, Dynamique 25 % (décision PO du 10/12/2026). Seules les valeurs des
-- paramètres changent : les placements des contrats déjà en gestion pilotée ne sont pas modifiés.
-- Valeur par défaut du fonds en euros, reprise par « Revenir aux valeurs par défaut » (/test/parametres).
alter table gestion.grille_horizon_per add column defaut_fonds_euros_pct numeric(5, 2);
alter table gestion.quota_non_cote_av add column defaut_fonds_euros_pct numeric(5, 2);

update gestion.grille_horizon_per g
set part_fonds_euros_pct   = d.fonds,
    defaut_fonds_euros_pct = d.fonds,
    modifie_le             = now()
from (values ('PRUDENT', 75), ('EQUILIBRE', 50), ('DYNAMIQUE', 25)) as d (profil, fonds)
where g.profil = d.profil;

update gestion.quota_non_cote_av q
set part_fonds_euros_pct   = d.fonds,
    defaut_fonds_euros_pct = d.fonds,
    modifie_le             = now()
from (values ('PRUDENT', 75), ('EQUILIBRE', 50), ('DYNAMIQUE', 25)) as d (profil, fonds)
where q.profil = d.profil;
