package com.example.compteunique.credit;

import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.compte.EvenementSecurite;
import com.example.compteunique.credit.AccesDocument.Acces;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.DocumentRefuse.Refus;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.securite.JournalSecurite;

/** CU-604 : trace des accès aux justificatifs. Une réussite s'écrit avec l'opération, un refus même si elle est annulée. */
@Service
@Loggable
public class TraceDocuments {

	private final AccesDocumentRepository acces;
	private final JournalSecurite securite;
	private final DateMetier dateMetier;

	public TraceDocuments(AccesDocumentRepository acces, JournalSecurite securite, DateMetier dateMetier) {
		this.acces = acces;
		this.securite = securite;
		this.dateMetier = dateMetier;
	}

	@Transactional
	public void reussi(Acces quoi, long dossierId, TypeDocument type) {
		enregistrer(quoi, AccesDocument.REUSSI, dossierId, type);
	}

	/** Dossier ou document d'une autre cliente : le journal de sécurité garde aussi qui a essayé. */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void intrusion(Acces quoi, long dossierId, TypeDocument type, UUID auteur) {
		enregistrer(quoi, Refus.INTROUVABLE.name(), dossierId, type);
		securite.enregistrer(EvenementSecurite.documentRefuse(auteur, dateMetier.maintenant().toOffsetDateTime()));
	}

	/** Fait l'opération ; si elle est refusée, garde la raison. À appeler hors transaction. */
	<T> T suivre(Acces quoi, long dossierId, TypeDocument type, Supplier<T> operation) {
		try {
			return operation.get();
		} catch (DocumentRefuse refus) {
			enregistrer(quoi, refus.getRefus().name(), dossierId, type);
			throw refus;
		}
	}

	private void enregistrer(Acces quoi, String resultat, long dossierId, TypeDocument type) {
		acces.save(new AccesDocument(dateMetier.maintenant().toOffsetDateTime(), quoi, resultat, dossierId, type));
	}

}
