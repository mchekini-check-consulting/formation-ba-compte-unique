-- Suivi du contrat (PO 04/12/2026, « Versé le … · investi le … ») : ordre d'origine d'un mouvement du registre,
-- retrouvé par l'événement « ordre exécuté » qui l'a créé.
create index execution_ordre_evenement on execution.execution_ordre (evenement_id);
