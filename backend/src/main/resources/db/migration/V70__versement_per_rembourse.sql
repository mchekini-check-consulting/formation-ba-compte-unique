-- CU-569 : versement PER rejeté puis remboursé, décisions PO du 22 et du 23/12/2026. Ajout seulement : les parts de la
-- signature restent en base ; celles après remboursement sont calculées (VersementPer).
alter table fiscalite.versement_per
    -- total remboursé sur le compte courant, tous ordres du versement confondus
    add column montant_rembourse numeric(15, 2) not null default 0,
    add constraint versement_per_rembourse check (montant_rembourse >= 0 and montant_rembourse <= montant);
