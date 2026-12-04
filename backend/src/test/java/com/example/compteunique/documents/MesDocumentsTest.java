package com.example.compteunique.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Iban;
import com.example.compteunique.documents.MesDocuments.Copie;
import com.example.compteunique.documents.MesDocuments.DocumentIntrouvable;
import com.example.compteunique.documents.MesDocuments.Resume;

// CU-34 : « Mes documents » : copie conservée à la signature avec son empreinte, consultée par la seule cliente.
class MesDocumentsTest {

	private static final OffsetDateTime SIGNEE_LE = OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC);
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final NouveauDocument CONVENTION = new NouveauDocument(TypeDocument.CONVENTION_LIVRET_A,
			"Convention de Livret A", "V1", "Texte signé", SIGNEE_LE, 12L);

	private final CompteService comptes = mock(CompteService.class);
	private final DocumentSigneRepository documents = mock(DocumentSigneRepository.class);
	private final MesDocuments service = new MesDocuments(comptes, documents);

	@BeforeEach
	void clienteConnectee() {
		when(comptes.compteCourant("jeton"))
				.thenReturn(new Compte(7L, CLIENTE, Iban.de("99000000001"), 3L, SIGNEE_LE.minusDays(30)));
		when(documents.save(any())).thenAnswer(appel -> appel.getArgument(0));
	}

	@Test
	void copieConserveeAvecSonEmpreinte() {
		DocumentSigne document = service.conserver(CLIENTE, CONVENTION);

		assertThat(document.getReference()).hasSize(36);
		assertEquals(CLIENTE, document.getCustomerId());
		assertEquals(TypeDocument.CONVENTION_LIVRET_A, document.getType());
		assertEquals("Convention de Livret A", document.getTitre());
		assertEquals("V1", document.getVersion());
		assertEquals("Texte signé", document.getContenu());
		assertEquals(SIGNEE_LE, document.getSigneLe());
		assertEquals(12L, document.getLivretAId());
		// SHA-256 du contenu, en hexadécimal.
		assertEquals(MesDocuments.empreinte("Texte signé"), document.getEmpreinte());
		assertThat(document.getEmpreinte()).matches("[0-9a-f]{64}");
		assertThat(MesDocuments.empreinte("Texte modifié")).isNotEqualTo(document.getEmpreinte());
	}

	@Test
	void listeDesDocumentsDeLaCliente() {
		DocumentSigne document = new DocumentSigne(CLIENTE, CONVENTION, "e");
		when(documents.findByCustomerIdOrderBySigneLeDescIdDesc(CLIENTE)).thenReturn(List.of(document));

		assertEquals(List.of(new Resume(document.getReference(), TypeDocument.CONVENTION_LIVRET_A,
				"Convention de Livret A", SIGNEE_LE)), service.lister("jeton"));
	}

	@Test
	void copieDUnDocumentDeLaCliente() {
		DocumentSigne document = new DocumentSigne(CLIENTE, CONVENTION, "e");
		when(documents.findByReferenceAndCustomerId(document.getReference(), CLIENTE))
				.thenReturn(Optional.of(document));

		assertEquals(new Copie(document.getReference(), TypeDocument.CONVENTION_LIVRET_A, "Convention de Livret A",
				"V1", "Texte signé", "e", SIGNEE_LE), service.lire("jeton", document.getReference()));
	}

	// Document d'une autre cliente (ou inexistant) : introuvable, rien n'est montré.
	@Test
	void documentDUneAutreClienteIntrouvable() {
		when(documents.findByReferenceAndCustomerId("ref", CLIENTE)).thenReturn(Optional.empty());

		assertEquals(MesDocuments.INTROUVABLE,
				assertThrows(DocumentIntrouvable.class, () -> service.lire("jeton", "ref")).getMessage());
	}

}
