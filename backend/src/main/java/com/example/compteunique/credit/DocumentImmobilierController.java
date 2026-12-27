package com.example.compteunique.credit;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.credit.DocumentsImmobiliers.AutresBanques;
import com.example.compteunique.credit.DocumentsImmobiliers.Telechargement;
import com.example.compteunique.credit.DocumentsImmobiliers.Vue;

// CU-604 : justificatifs d'un dossier de prêt immobilier (session obligatoire). Le document visé est dans le corps de la
// demande : l'adresse ne contient que des numéros.
// GET    /dossiers-credit-immo/{id}/documents                    : documents demandés et déposés
// POST   /dossiers-credit-immo/{id}/documents                    : formulaire {document, fichier} dépose ou remplace -> liste
// PUT    /dossiers-credit-immo/{id}/documents/autres-banques     : {aucun} -> liste
// GET    /dossiers-credit-immo/{id}/documents/fichiers/{fichier} : téléchargement
// DELETE /dossiers-credit-immo/{id}/documents/fichiers/{fichier} -> liste
// Refus : {message} : 400 fichier refusé, 404 introuvable ou d'une autre cliente, 409 action impossible, 503 dépôt ou
// antivirus indisponible ; 401 sans session.
@RestController
@RequestMapping("/dossiers-credit-immo/{id}/documents")
public class DocumentImmobilierController {

	private static final String COOKIE = ConnexionController.COOKIE_SESSION;

	private final DocumentsImmobiliers documents;

	public DocumentImmobilierController(DocumentsImmobiliers documents) {
		this.documents = documents;
	}

	public record Refus(String message) {
	}

	@GetMapping
	public Vue consulter(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id) {
		return documents.consulter(jetonSession, id);
	}

	@PostMapping
	public Vue deposer(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestParam("document") String document,
			@RequestParam(name = "fichier", required = false) List<MultipartFile> fichier) {
		return documents.deposer(jetonSession, id, document, fichier);
	}

	@PutMapping("/autres-banques")
	public Vue declarerAutresBanques(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@RequestBody AutresBanques reponse) {
		return documents.declarerAutresBanques(jetonSession, id, reponse);
	}

	/** Jamais affiché ni exécuté dans la page : toujours un téléchargement, avec le type constaté par le serveur. */
	@GetMapping("/fichiers/{fichier}")
	public ResponseEntity<byte[]> telecharger(@CookieValue(name = COOKIE, required = false) String jetonSession,
			@PathVariable long id, @PathVariable long fichier) {
		return reponse(documents.telecharger(jetonSession, id, fichier));
	}

	/** Partagé avec les justificatifs de virement (CU-707). */
	public static ResponseEntity<byte[]> reponse(Telechargement t) {
		return ResponseEntity.ok().contentType(t.format().type)
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment().filename(t.nom(), StandardCharsets.UTF_8).build().toString())
				.header("X-Content-Type-Options", "nosniff")
				.header("Content-Security-Policy", "default-src 'none'; sandbox").body(t.contenu());
	}

	@DeleteMapping("/fichiers/{fichier}")
	public Vue supprimer(@CookieValue(name = COOKIE, required = false) String jetonSession, @PathVariable long id,
			@PathVariable long fichier) {
		return documents.supprimer(jetonSession, id, fichier);
	}

	@ExceptionHandler(DemandeRefusee.class)
	public ResponseEntity<Refus> refus(DemandeRefusee refus) {
		return ResponseEntity.status(refus.getStatut()).body(new Refus(refus.getMessage()));
	}

	@ExceptionHandler(ClienteNonConnecteeException.class)
	public ResponseEntity<Void> nonConnectee() {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	@ExceptionHandler(CompteInaccessibleException.class)
	public ResponseEntity<Refus> sansCompte() {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(new Refus(DossiersImmobiliers.COMPTE_REQUIS));
	}

}
