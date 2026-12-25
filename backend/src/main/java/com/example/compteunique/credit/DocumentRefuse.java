package com.example.compteunique.credit;

import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;

/** CU-604 : accès refusé à un justificatif. Rien n'est enregistré, sauf la trace, où le nom du refus sert de résultat. */
class DocumentRefuse extends DemandeRefusee {

	private static final long serialVersionUID = 1L;

	enum Refus {
		INTROUVABLE(HttpStatus.NOT_FOUND, "Document introuvable"),
		COMPTE_CLOTURE(HttpStatus.CONFLICT, "Votre compte courant n'est plus ouvert : vous pouvez seulement télécharger ou "
				+ "supprimer vos documents."),
		A_CONFIRMER(HttpStatus.CONFLICT, "Confirmez vos informations dans le récapitulatif pour déposer vos documents."),
		DEPOT_INDISPONIBLE(HttpStatus.SERVICE_UNAVAILABLE, "Le dépôt est indisponible pour le moment. Réessayez plus tard."),
		LIMITE_TOTALE(HttpStatus.SERVICE_UNAVAILABLE, DEPOT_INDISPONIBLE.message),
		UN_SEUL_FICHIER(HttpStatus.BAD_REQUEST, "Déposez un seul fichier à la fois."),
		VIDE(HttpStatus.BAD_REQUEST, "Ce fichier est vide. Choisissez un autre fichier."),
		TROP_LOURD(HttpStatus.BAD_REQUEST, "Fichier trop lourd : 10 Mo maximum."),
		FORMAT(HttpStatus.BAD_REQUEST, "Ce fichier n'est pas accepté : déposez un PDF, un PNG ou un JPEG."),
		ABIME(HttpStatus.BAD_REQUEST, "Ce fichier est abîmé : nous ne pouvons pas le lire. Déposez une autre copie."),
		MOT_DE_PASSE(HttpStatus.BAD_REQUEST, "Ce PDF demande un mot de passe. Déposez une copie sans mot de passe."),
		TROP_COMPLEXE(HttpStatus.BAD_REQUEST, "Ce fichier est trop long à vérifier. Déposez une copie plus simple, par exemple "
				+ "un scan ou une photo du document."),
		VIRUS(HttpStatus.BAD_REQUEST, "Un virus a été trouvé dans ce fichier : il n'a pas été enregistré. Déposez un autre "
				+ "fichier."),
		ANTIVIRUS_INDISPONIBLE(HttpStatus.SERVICE_UNAVAILABLE, "Nous n'avons pas pu vérifier ce fichier : il n'a pas été "
				+ "enregistré. Réessayez dans quelques minutes."),
		NOMBRE_MAX(HttpStatus.CONFLICT, "Ce document a déjà 5 fichiers, le maximum. Supprimez un fichier avant d'en ajouter un."),
		PLACE_DOSSIER(HttpStatus.CONFLICT, "Vos documents ne peuvent pas dépasser 100 Mo en tout. Déposez un fichier plus léger "
				+ "ou supprimez un fichier."),
		ACCEPTE(HttpStatus.CONFLICT, "Ce document est accepté : vous ne pouvez plus le modifier."),
		A_REMPLACER(HttpStatus.CONFLICT, "Déposez un nouveau fichier : il remplacera l'ancien."),
		PLUS_TARD(HttpStatus.CONFLICT, "Vous pourrez déposer ce document quand vous aurez trouvé votre logement."),
		PLUS_DEMANDE(HttpStatus.CONFLICT, "Ce document n'est plus demandé."),
		ILLISIBLE(HttpStatus.SERVICE_UNAVAILABLE, "Ce fichier ne peut pas être lu pour le moment. Réessayez plus tard.");

		final HttpStatus statut;
		final String message;

		Refus(HttpStatus statut, String message) {
			this.statut = statut;
			this.message = message;
		}
	}

	private final Refus refus;

	DocumentRefuse(Refus refus) {
		super(refus.statut, refus.message);
		this.refus = refus;
	}

	Refus getRefus() {
		return refus;
	}

}
