package com.example.compteunique.recette;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.example.compteunique.dossier.Categories.StatutDossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.dossier.RepriseDossierRepository;
import com.example.compteunique.dossier.ReprisesDossier;
import com.example.compteunique.logging.Loggable;

/**
 * Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence » quand le poste n'a pas de caméra. Liste
 * les dossiers d'ouverture bloqués à l'étape selfie (pièce vérifiée, aucun selfie conclusif, dossier encore « En cours
 * de vérification ») et enregistre pour l'un d'eux un selfie conforme avec le bouchon existant. Aucune donnée
 * personnelle : la référence du dossier (aléatoire) et sa date de début.
 */
@Service
@Loggable
public class PresenceTest {

	static final String PAGE = "/test/presence";
	static final String PAS_EN_ATTENTE = "Ce dossier n'attend pas la vérification de présence.";
	static final String CORRESPONDANCE = "CORRESPONDANCE";

	private final BouchonSelfie bouchon;
	private final DossierRepository dossiers;
	private final RepriseDossierRepository reprises;
	private final JournalRecette journal;

	public PresenceTest(BouchonSelfie bouchon, DossierRepository dossiers, RepriseDossierRepository reprises,
			JournalRecette journal) {
		this.bouchon = bouchon;
		this.dossiers = dossiers;
		this.reprises = reprises;
		this.journal = journal;
	}

	/** Un dossier bloqué : sa référence et sa date de début (saisie de l'identité). */
	public record DossierEnAttente(String reference, OffsetDateTime commenceLe) {
	}

	@Transactional(readOnly = true)
	public List<DossierEnAttente> enAttente() {
		return listerEnAttente();
	}

	/** Valide l'étape pour ce dossier, comme si le selfie était conforme, et l'inscrit au journal de recette. */
	@Transactional
	public void passer(String reference) {
		boolean enAttente = listerEnAttente().stream().anyMatch(d -> d.reference().equals(reference));
		if (!enAttente) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, PAS_EN_ATTENTE);
		}
		String resultat = bouchon.selfieConforme(reference);
		if (!CORRESPONDANCE.equals(resultat)) {
			throw new BouchonSelfie.SansReponse(null);
		}
		journal.enregistrer(PAGE, "Dossier " + reference + " : vérification de présence", "en attente",
				"passée (selfie conforme simulé)");
	}

	private List<DossierEnAttente> listerEnAttente() {
		List<String> references = bouchon.presencesEnAttente().stream().map(BouchonSelfie.EnAttente::dossierId)
				.toList();
		if (references.isEmpty()) {
			return List.of();
		}
		// CU-573 : une reprise attend aussi le selfie, sous sa propre référence.
		return Stream.concat(
				dossiers.findByReferenceInAndStatut(references, StatutDossier.EN_COURS_DE_VERIFICATION).stream()
						.map(d -> new DossierEnAttente(d.getReference(), d.getSaisiLe())),
				reprises.findByReferenceInAndCreeeLeAfter(references,
						OffsetDateTime.now().minus(ReprisesDossier.VALIDITE)).stream()
						.map(r -> new DossierEnAttente(r.getReference(), r.getCreeeLe())))
				.sorted(Comparator.comparing(DossierEnAttente::commenceLe,
						Comparator.nullsLast(Comparator.reverseOrder())))
				.toList();
	}

}
