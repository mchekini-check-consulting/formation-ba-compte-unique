-- CU-297 : canal par lequel la cliente a lancé l'ouverture de son Livret A (ESPACE_CLIENT ou SITE).
-- Vide pour les demandes créées avant cette version : leur canal n'est pas connu.
alter table demande_livret_a add column canal varchar(20);
