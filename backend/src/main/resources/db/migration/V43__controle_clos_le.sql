-- CU-10 : un contrôle clos (nouvelle saisie du versement, ou clôture depuis /test/ppe) garde son résultat et la décision
-- du responsable ; sa clôture est une date. Les contrôles déjà passés au statut CLOS restent tels quels.
alter table conformite.controle add column clos_le timestamp with time zone;
