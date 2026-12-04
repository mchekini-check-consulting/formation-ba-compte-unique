package com.example.compteunique.documents;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.documents.MesDocuments.Copie;
import com.example.compteunique.documents.MesDocuments.DocumentIntrouvable;
import com.example.compteunique.documents.MesDocuments.Resume;

// CU-34 : « Mes documents » de la cliente connectée (session obligatoire).
// GET /documents             : [{reference, type, titre, signeLe}], le plus récent d'abord.
// GET /documents/{reference} : {reference, type, titre, version, contenu, empreinte, signeLe} ; 404 s'il est absent
//                              ou appartient à une autre cliente.
@RestController
@RequestMapping("/documents")
public class DocumentsController {

	static final String SANS_COMPTE = "Aucun compte courant";

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final MesDocuments service;

	public DocumentsController(MesDocuments service) {
		this.service = service;
	}

	public record Refus(String message) {
	}

	@GetMapping
	public List<Resume> lister(@CookieValue(name = COOKIE, required = false) String jetonSession) {
		return service.lister(jetonSession);
	}

	@GetMapping("/{reference}")
	public Copie lire(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable String reference) {
		return service.lire(jetonSession, reference);
	}

	@ExceptionHandler(DocumentIntrouvable.class)
	public ResponseEntity<Refus> introuvable(DocumentIntrouvable erreur) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(erreur.getMessage()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Refus(SANS_COMPTE));
	}

}
