package com.example.compteunique.documents;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.logging.Loggable;

/**
 * CU-34 : « Mes documents ». Un parcours de signature conserve la copie du document signé ({@link #conserver}), dans
 * la même opération que la signature ; la cliente connectée consulte ensuite ses seuls documents.
 */
@Service
@Loggable
public class MesDocuments {

	static final String INTROUVABLE = "Document introuvable.";

	/** Ligne de la liste « Mes documents » (sans le contenu). */
	public record Resume(String reference, TypeDocument type, String titre, OffsetDateTime signeLe) {

		static Resume de(DocumentSigne document) {
			return new Resume(document.getReference(), document.getType(), document.getTitre(),
					document.getSigneLe());
		}

	}

	/** Copie complète d'un document signé. */
	public record Copie(String reference, TypeDocument type, String titre, String version, String contenu,
			String empreinte, OffsetDateTime signeLe) {

		static Copie de(DocumentSigne document) {
			return new Copie(document.getReference(), document.getType(), document.getTitre(), document.getVersion(),
					document.getContenu(), document.getEmpreinte(), document.getSigneLe());
		}

	}

	private final CompteService comptes;
	private final DocumentSigneRepository documents;

	public MesDocuments(CompteService comptes, DocumentSigneRepository documents) {
		this.comptes = comptes;
		this.documents = documents;
	}

	/** Conserve la copie d'un document signé, avec l'empreinte SHA-256 de son contenu. */
	@Transactional
	public DocumentSigne conserver(UUID customerId, NouveauDocument document) {
		return documents.save(new DocumentSigne(customerId, document, empreinte(document.contenu())));
	}

	/** Documents signés de la cliente connectée, le plus récent d'abord. */
	@Transactional(readOnly = true)
	public List<Resume> lister(String jetonSession) {
		return documents.findByCustomerIdOrderBySigneLeDescIdDesc(customerId(jetonSession)).stream().map(Resume::de)
				.toList();
	}

	/** Copie d'un document de la cliente connectée ; introuvable s'il appartient à une autre cliente. */
	@Transactional(readOnly = true)
	public Copie lire(String jetonSession, String reference) {
		return documents.findByReferenceAndCustomerId(reference, customerId(jetonSession)).map(Copie::de)
				.orElseThrow(DocumentIntrouvable::new);
	}

	private UUID customerId(String jetonSession) {
		return comptes.compteCourant(jetonSession).getCustomerId();
	}

	static String empreinte(String contenu) {
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(contenu.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 indisponible", e);
		}
	}

	/** Document absent, ou appartenant à une autre cliente. */
	public static class DocumentIntrouvable extends RuntimeException {

		private static final long serialVersionUID = 1L;

		DocumentIntrouvable() {
			super(INTROUVABLE);
		}

	}

}
