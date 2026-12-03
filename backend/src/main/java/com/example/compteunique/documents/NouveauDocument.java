package com.example.compteunique.documents;

import java.time.OffsetDateTime;

/** CU-34 : document à conserver au moment de sa signature ; livretAId est vide pour un document sans Livret A. */
public record NouveauDocument(TypeDocument type, String titre, String version, String contenu, OffsetDateTime signeLe,
		Long livretAId) {
}
