-- CU-708 (PO, 26/12/2026) : comparer avec l'offre d'une autre banque. Maximum des frais de gestion : 5 % (3 % avant) ;
-- nouveau maximum des frais sur versement : 5 %.
-- Une ligne n'est jamais modifiée : la version en vigueur est copiée (rendements et statut provisoire compris) avec les
-- nouvelles limites, à la date du jour. Lignes futures non traitées : il n'y en a pas sur dev (vérifié par le PO
-- le 26/12/2026). Si une version commence déjà ce jour-là, la nouvelle commence le lendemain.
alter table simulateur.parametre_simulateur_av
    add column frais_versement_max_pct numeric(5, 2) not null default 5 check (frais_versement_max_pct between 0 and 100);
alter table simulateur.parametre_simulateur_per
    add column frais_versement_max_pct numeric(5, 2) not null default 5 check (frais_versement_max_pct between 0 and 100);

insert into simulateur.parametre_simulateur_av (debut_validite, rendement_uc_prudent_pct, rendement_uc_equilibre_pct,
                                                rendement_uc_dynamique_pct, rendement_uc_libre_pct,
                                                frais_fonds_euros_defaut_pct, versement_initial_min, versement_max,
                                                duree_min_ans, duree_max_ans, rendement_max_pct, frais_max_pct,
                                                frais_versement_max_pct, valide_conformite)
select greatest((now() at time zone 'Europe/Paris')::date, debut_validite + 1), rendement_uc_prudent_pct,
       rendement_uc_equilibre_pct, rendement_uc_dynamique_pct, rendement_uc_libre_pct, frais_fonds_euros_defaut_pct,
       versement_initial_min, versement_max, duree_min_ans, duree_max_ans, rendement_max_pct, 5, 5, valide_conformite
from simulateur.parametre_simulateur_av
where debut_validite <= (now() at time zone 'Europe/Paris')::date
order by debut_validite desc
limit 1;

insert into simulateur.parametre_simulateur_per (debut_validite, rendement_uc_prudent_pct, rendement_uc_equilibre_pct,
                                                 rendement_uc_dynamique_pct, rendement_uc_libre_pct,
                                                 taux_conversion_par_age, age_actuel_min, age_actuel_max,
                                                 age_depart_min, age_depart_max, age_depart_defaut, versement_max,
                                                 rendement_max_pct, frais_max_pct, frais_versement_max_pct,
                                                 valide_conformite)
select greatest((now() at time zone 'Europe/Paris')::date, debut_validite + 1), rendement_uc_prudent_pct,
       rendement_uc_equilibre_pct, rendement_uc_dynamique_pct, rendement_uc_libre_pct, taux_conversion_par_age,
       age_actuel_min, age_actuel_max, age_depart_min, age_depart_max, age_depart_defaut, versement_max,
       rendement_max_pct, 5, 5, valide_conformite
from simulateur.parametre_simulateur_per
where debut_validite <= (now() at time zone 'Europe/Paris')::date
order by debut_validite desc
limit 1;
