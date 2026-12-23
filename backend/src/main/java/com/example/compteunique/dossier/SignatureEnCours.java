package com.example.compteunique.dossier;

/**
 * CU-573 : ce que le contrôle de doublon demande au module Signature. Interface définie ici et réalisée par Signature, qui
 * dépend déjà de Dossier : pas de dépendance circulaire.
 */
public interface SignatureEnCours {

	/** Un code SMS a déjà été demandé pour ce dossier, et la convention n'est ni signée ni annulée. */
	boolean signatureEnCours(Long dossierId);

	/** Le code déjà envoyé n'est plus accepté ; un nouveau doit partir. Sans effet si aucun n'avait été demandé. */
	void invaliderCode(Long dossierId);

}
