-- CU-705 et CU-706 (PO, 25/12/2026) : plusieurs assurances vie et plusieurs PER par cliente, sans nombre maximum.
-- Aucune ligne supprimée : contrats, souscriptions en cours et lectures existants sont gardés.

alter table gestion.contrat_gestion drop constraint contrat_gestion_customer_id_produit_key;
create index contrat_gestion_cliente on gestion.contrat_gestion (customer_id, produit);

-- Une seule souscription non signée à la fois par cliente et par produit. Statuts : EN_COURS, SIGNEE, ABANDONNEE.
alter table souscription.souscription drop constraint souscription_customer_id_produit_key;
create unique index souscription_en_cours on souscription.souscription (customer_id, produit) where statut = 'EN_COURS';
create index souscription_cliente on souscription.souscription (customer_id, produit);
alter table souscription.souscription add column abandonnee_le timestamp with time zone;

-- Lecture des documents : rattachée à la souscription dès son premier versement (souscription_id) ; à la signature ou à
-- l'abandon, elle a servi (servie_le) et ne compte plus. Sans souscription_id ni servie_le : pour le contrat à venir.
alter table decouverte.consultation_document
    add column souscription_id bigint,
    add column servie_le       timestamp with time zone;

update decouverte.consultation_document d
set souscription_id = s.id,
    servie_le       = s.signee_le -- vide pour une souscription en cours : elle garde ses lectures
from souscription.souscription s
where s.customer_id = d.customer_id and s.produit = d.produit;

-- Contrats de test : sans souscription.
update decouverte.consultation_document d
set servie_le = c.cree_le
from gestion.contrat_gestion c
where c.customer_id = d.customer_id and c.produit = d.produit and d.souscription_id is null;
