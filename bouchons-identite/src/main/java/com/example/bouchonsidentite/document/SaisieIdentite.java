package com.example.bouchonsidentite.document;

import java.time.LocalDate;

// Identité saisie par le client (US-01), comparée aux données lues sur la pièce.
// dateExpiration est facultative : si elle n'est pas fournie, elle n'est pas contrôlée.
// typePiece et nationalite (facultatifs, codes de l'écran : CARTE_NATIONALE_IDENTITE, FRANCE...) servent à l'exception
// des cartes d'identité françaises prolongées de 5 ans (PO, 13/12/2026) ; absents, l'exception ne s'applique pas.
public record SaisieIdentite(String nomNaissance, String prenoms, LocalDate dateNaissance, LocalDate dateExpiration,
		String typePiece, String nationalite) {

	public SaisieIdentite(String nomNaissance, String prenoms, LocalDate dateNaissance, LocalDate dateExpiration) {
		this(nomNaissance, prenoms, dateNaissance, dateExpiration, null, null);
	}

}
