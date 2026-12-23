package com.example.compteunique.dossier;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.EvenementSecurite;
import com.example.compteunique.connexion.IdentifiantConnexion;
import com.example.compteunique.connexion.IdentifiantConnexionRepository;
import com.example.compteunique.connexion.StatutIdentifiant;
import com.example.compteunique.dossier.Categories.StatutDossier;
import com.example.compteunique.dossier.OuvertureRefuseeException.EtapeReprise;
import com.example.compteunique.dossier.OuvertureRefuseeException.Refus;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.securite.JournalSecurite;

// CU-9 (US-04) : une personne (même pièce OU même identité) n'a qu'un seul profil client et qu'un
// seul dossier d'ouverture en cours, et une ouverture annulée par contrôle ne recommence pas en
// ligne. Priorité : profil existant, puis dossier annulé par contrôle, puis dossier en cours.
// Ne s'applique qu'à l'ouverture de compte : la souscription d'un produit par un client existant
// ne passe pas par ici (critère 13). Rien n'est modifié sur le profil ou le dossier existant.
@Service
@Loggable
public class ControleDoublon {

	/** Dossier en cours : la personne doit le reprendre. */
	static final Set<StatutDossier> EN_COURS = Set.of(StatutDossier.EN_COURS_DE_VERIFICATION, StatutDossier.ACCEPTE,
			StatutDossier.CONVENTION_SIGNEE, StatutDossier.CREATION_A_RELANCER);

	private final DossierRepository dossiers;
	private final CompteRepository comptes;
	private final IdentifiantConnexionRepository identifiants;
	private final JournalSecurite journal;
	private final SignatureEnCours signatures;
	private final RepriseDossierRepository reprises;

	public ControleDoublon(DossierRepository dossiers, CompteRepository comptes,
			IdentifiantConnexionRepository identifiants, JournalSecurite journal, SignatureEnCours signatures,
			RepriseDossierRepository reprises) {
		this.dossiers = dossiers;
		this.comptes = comptes;
		this.identifiants = identifiants;
		this.journal = journal;
		this.signatures = signatures;
		this.reprises = reprises;
	}

	/**
	 * Refuse l'ouverture (OuvertureRefuseeException) si la personne est déjà connue ; l'événement
	 * est journalisé sans numéro de pièce ni identité (critère 15).
	 */
	public void verifier(String reference, IdentiteRequete identite, OffsetDateTime maintenant) {
		if (reprises.existsByReference(reference)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "référence d'une reprise");
		}
		Optional<Dossier> enCours = refuserSiConnue(reference, identite, maintenant).stream()
				.filter(dossier -> EN_COURS.contains(dossier.getStatut()))
				.max(Comparator.comparing(Dossier::getDerniereActionLe));
		if (enCours.isPresent()) {
			exigerReprise(enCours.get(), identite, maintenant);
		}
	}

	/** CU-573 : code SMS déjà demandé, la saisie ne remplace plus celle du dossier ; elle passe par une reprise. */
	void verifierVerrou(Dossier dossier, IdentiteRequete identite, OffsetDateTime maintenant) {
		if (signatures.signatureEnCours(dossier.getId())) {
			exigerReprise(dossier, identite, maintenant);
		}
	}

	/** Profil existant ou dossier annulé par contrôle : refus. Sinon, les autres dossiers de la même personne. */
	List<Dossier> refuserSiConnue(String reference, IdentiteRequete identite, OffsetDateTime maintenant) {
		List<Dossier> memePersonne = dossiers.memePersonne(reference, identite.typePiece().name(),
				normaliser(identite.numeroPiece()), normaliser(identite.nomNaissance()), normaliser(identite.prenoms()),
				identite.dateNaissance(), normaliser(identite.communeNaissance()), identite.paysNaissance().name());
		Optional<Refus> profil = refusProfil(memePersonne);
		if (profil.isPresent()) {
			refuser(new OuvertureRefuseeException(profil.get()), maintenant);
		}
		if (memePersonne.stream().anyMatch(ControleDoublon::annuleParControle)) {
			refuser(new OuvertureRefuseeException(Refus.OUVERTURE_ANNULEE), maintenant);
		}
		return memePersonne;
	}

	/**
	 * CU-573 : la référence du dossier n'est donnée, avec un accès direct à la signature, que si la pièce ET l'identité
	 * sont les siennes et qu'un code a déjà été demandé. Sinon la saisie attend dans une reprise, dont la référence est
	 * donnée à la place : pièce et selfie d'abord (ReprisesDossier).
	 */
	private void exigerReprise(Dossier existant, IdentiteRequete identite, OffsetDateTime maintenant) {
		journal.enregistrer(EvenementSecurite.dossier(EvenementSecurite.REPRISE_DOSSIER,
				Refus.OUVERTURE_EN_COURS.name(), maintenant));
		if (existant.getStatut() == StatutDossier.EN_COURS_DE_VERIFICATION && memePiece(existant, identite)
				&& memeIdentite(existant, identite) && signatures.signatureEnCours(existant.getId())) {
			throw new OuvertureRefuseeException(Refus.OUVERTURE_EN_COURS, existant.getReference(),
					EtapeReprise.SIGNATURE);
		}
		RepriseDossier reprise = reprises.save(new RepriseDossier(existant.getId(), identite, maintenant));
		throw new OuvertureRefuseeException(Refus.OUVERTURE_EN_COURS, reprise.getReference(), EtapeReprise.IDENTITE);
	}

	private static boolean memePiece(Dossier d, IdentiteRequete i) {
		return d.getTypePiece() == i.typePiece() && memeTexte(d.getNumeroPiece(), i.numeroPiece());
	}

	static boolean memeIdentite(Dossier d, IdentiteRequete i) {
		return d.getPaysNaissance() == i.paysNaissance() && i.dateNaissance().equals(d.getDateNaissance())
				&& memeTexte(d.getNomNaissance(), i.nomNaissance()) && memeTexte(d.getPrenoms(), i.prenoms())
				&& memeTexte(d.getCommuneNaissance(), i.communeNaissance());
	}

	private static boolean memeTexte(String enregistre, String saisi) {
		return enregistre != null && normaliser(enregistre).equals(normaliser(saisi));
	}

	private void refuser(OuvertureRefuseeException refus, OffsetDateTime maintenant) {
		journal.enregistrer(EvenementSecurite.dossier(EvenementSecurite.DOUBLON_DETECTE, refus.getRefus().name(),
				maintenant));
		throw refus;
	}

	/**
	 * Critères 1 à 3 : profil client existant = compte créé, statut ACTIF ; message selon que
	 * l'identifiant est activé ou non. Un identifiant activé l'emporte.
	 */
	private Optional<Refus> refusProfil(List<Dossier> memePersonne) {
		List<Long> identifiantsDesProfils = memePersonne.stream()
				.filter(dossier -> dossier.getStatut() == StatutDossier.COMPTE_OUVERT)
				.flatMap(dossier -> comptes.findByDossierId(dossier.getId()).stream())
				.filter(compte -> Compte.ACTIF.equals(compte.getStatut()))
				.map(Compte::getIdentifiantConnexionId)
				.toList();
		if (identifiantsDesProfils.isEmpty()) {
			return Optional.empty();
		}
		boolean active = identifiantsDesProfils.stream()
				.flatMap(id -> identifiants.findById(id).stream())
				.map(IdentifiantConnexion::getStatut)
				.anyMatch(StatutIdentifiant.ACTIF::equals);
		return Optional.of(active ? Refus.ESPACE_EXISTANT : Refus.ACTIVATION_ATTENDUE);
	}

	private static boolean annuleParControle(Dossier dossier) {
		return dossier.getStatut() == StatutDossier.ANNULE && dossier.getMotifAnnulation() != null
				&& dossier.getMotifAnnulation().estBloquant();
	}

	/** Majuscules, espaces et tirets ignorés (« Marie-Claire » = « marie claire »). */
	static String normaliser(String valeur) {
		return valeur.toUpperCase(Locale.ROOT).replace(" ", "").replace("-", "");
	}

}
