package com.example.compteunique.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.example.compteunique.documents.DocumentsController.Refus;
import com.example.compteunique.documents.MesDocuments.Copie;
import com.example.compteunique.documents.MesDocuments.DocumentIntrouvable;
import com.example.compteunique.documents.MesDocuments.Resume;

// CU-34 : routes de « Mes documents » et refus.
class DocumentsControllerTest {

	private static final OffsetDateTime SIGNEE_LE = OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC);

	private final MesDocuments service = mock(MesDocuments.class);
	private final DocumentsController controleur = new DocumentsController(service);

	@Test
	void listeEtCopie() {
		List<Resume> liste = List.of(new Resume("ref", TypeDocument.CONVENTION_LIVRET_A, "Convention", SIGNEE_LE));
		Copie copie = new Copie("ref", TypeDocument.CONVENTION_LIVRET_A, "Convention", "V1", "Texte", "e", SIGNEE_LE);
		when(service.lister("j")).thenReturn(liste);
		when(service.lire("j", "ref")).thenReturn(copie);

		assertEquals(liste, controleur.lister("j"));
		assertEquals(copie, controleur.lire("j", "ref"));
	}

	@Test
	void refus() {
		ResponseEntity<Refus> introuvable = controleur.introuvable(new DocumentIntrouvable());
		assertEquals(HttpStatus.NOT_FOUND, introuvable.getStatusCode());
		assertEquals(MesDocuments.INTROUVABLE, introuvable.getBody().message());

		ResponseEntity<Void> sansSession = controleur.nonConnectee();
		assertEquals(HttpStatus.UNAUTHORIZED, sansSession.getStatusCode());
		assertNull(sansSession.getBody());

		ResponseEntity<Refus> sansCompte = controleur.sansCompte();
		assertEquals(HttpStatus.NOT_FOUND, sansCompte.getStatusCode());
		assertEquals(DocumentsController.SANS_COMPTE, sansCompte.getBody().message());
	}

}
