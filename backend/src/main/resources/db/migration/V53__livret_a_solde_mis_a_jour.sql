-- CU-37 : date et heure de la dernière mise à jour du solde du Livret A, affichées avec le solde.
-- Valeur par défaut pour que l'ancienne version du code puisse encore ouvrir un Livret A pendant le déploiement ;
-- pour les Livrets A existants, le solde n'a pas bougé depuis l'ouverture.
alter table livret_a add column solde_mis_a_jour_le timestamp with time zone not null default now();
update livret_a set solde_mis_a_jour_le = ouvert_le;
