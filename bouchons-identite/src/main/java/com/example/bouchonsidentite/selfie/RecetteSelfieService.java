package com.example.bouchonsidentite.selfie;

import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.bouchonsidentite.commun.Textes;
import com.example.bouchonsidentite.document.StatutVerificationDocument;
import com.example.bouchonsidentite.logging.Loggable;
import com.example.bouchonsidentite.selfie.VerificationSelfieRepository.PresenceEnAttente;

// Outils de recette (PO, 13/12/2026) : lecture des selfies pour « Passer la vérification de présence ». Aucune donnée
// personnelle : seulement la référence du dossier, des dates et le résultat.
@Service
@Loggable
public class RecetteSelfieService {

	/** Nombre maximal de dossiers en attente listés. */
	static final int LIMITE = 50;

	private final VerificationSelfieRepository selfies;

	public RecetteSelfieService(VerificationSelfieRepository selfies) {
		this.selfies = selfies;
	}

	/** Dernier résultat de selfie du dossier, ou null s'il n'y en a pas encore. */
	@Transactional(readOnly = true)
	public ResultatSelfie dernier(String dossierId) {
		return selfies.findTopByDossierIdOrderByIdDesc(Textes.obligatoire(dossierId, "dossierId"))
				.map(VerificationSelfie::getResultat).orElse(null);
	}

	@Transactional(readOnly = true)
	public List<PresenceEnAttente> enAttente() {
		return selfies.presencesEnAttente(StatutVerificationDocument.VERIFIE, ResultatSelfie.INDISPONIBILITE_TECHNIQUE,
				Limit.of(LIMITE));
	}

}
