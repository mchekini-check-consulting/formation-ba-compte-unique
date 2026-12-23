package com.example.compteunique.dossier;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.example.compteunique.compte.EvenementSecurite;
import com.example.compteunique.conformite.ServiceSanctions;
import com.example.compteunique.conformite.ServiceSanctions.Identite;
import com.example.compteunique.conformite.ServiceSanctions.Resultat;
import com.example.compteunique.dossier.Categories.ResultatControle;
import com.example.compteunique.dossier.Categories.StatutDossier;
import com.example.compteunique.dossier.OuvertureRefuseeException.EtapeReprise;
import com.example.compteunique.dossier.OuvertureRefuseeException.Refus;
import com.example.compteunique.dossier.PartenaireIdentification.Reponse;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.securite.JournalSecurite;

/**
 * CU-573 (PO, 23/12/2026) : reprise d'un dossier existant. Contrôles sanctions et PEP, puis pièce, puis selfie, chacun
 * demandé par le serveur. Le dossier n'est modifié qu'à la fin, en une seule fois. Les appels extérieurs se font hors
 * transaction ; chaque enregistrement verrouille le dossier.
 */
@Service
@Loggable
public class ReprisesDossier {

	public static final Duration VALIDITE = Duration.ofHours(24);
	static final String PLUS_VALABLE = "reprise terminée ou plus valable";
	static final String NON_ABOUTIE = "La vérification n'a pas abouti. Votre ouverture de compte en cours n'a pas été "
			+ "modifiée.";

	private final RepriseDossierRepository reprises;
	private final DossierRepository dossiers;
	private final ControleDoublon doublons;
	private final SignatureEnCours signatures;
	private final ServiceSanctions sanctions;
	private final PartenaireIdentification partenaire;
	private final JournalSecurite journal;
	private final TransactionTemplate transactions;
	private final Clock horloge;

	@Autowired
	@SuppressWarnings("PMD.ExcessiveParameterList")
	public ReprisesDossier(RepriseDossierRepository reprises, DossierRepository dossiers, ControleDoublon doublons,
			SignatureEnCours signatures, ServiceSanctions sanctions, PartenaireIdentification partenaire,
			JournalSecurite journal, TransactionTemplate transactions) {
		this(reprises, dossiers, doublons, signatures, sanctions, partenaire, journal, transactions,
				Clock.systemDefaultZone());
	}

	@SuppressWarnings("PMD.ExcessiveParameterList")
	ReprisesDossier(RepriseDossierRepository reprises, DossierRepository dossiers, ControleDoublon doublons,
			SignatureEnCours signatures, ServiceSanctions sanctions, PartenaireIdentification partenaire,
			JournalSecurite journal, TransactionTemplate transactions, Clock horloge) {
		this.reprises = reprises;
		this.dossiers = dossiers;
		this.doublons = doublons;
		this.signatures = signatures;
		this.sanctions = sanctions;
		this.partenaire = partenaire;
		this.journal = journal;
		this.transactions = transactions;
		this.horloge = horloge;
	}

	/**
	 * Réponse à l'écran. suite : POURSUIVRE, ANNULER (reprise terminée) ou recommencer l'étape ; etape : où continuer
	 * après le selfie ; dossierAnnule : le dossier lui-même est annulé, pas seulement la reprise.
	 */
	public record ReponseReprise(String suite, String motif, String message, ControlesRequete controles,
			boolean dossierAnnule, EtapeReprise etape) {

		private static ReponseReprise poursuivre(EtapeReprise etape) {
			return new ReponseReprise(PartenaireIdentification.POURSUIVRE, null, null, null, false, etape);
		}
	}

	private enum MotifRefus {
		SANCTIONS, PIECE, SELFIE
	}

	/** casDeTest : résultat demandé au bouchon (/test/scenarios), vide sinon. */
	public ReponseReprise controler(String reference, String casDeTest) {
		RepriseDossier demande = valable(reference);
		IdentiteRequete i = demande.getIdentite();
		Resultat resultat = sanctions.interroger(new Identite(i.nomNaissance(), i.prenoms(), i.dateNaissance(),
				i.nationalite().name(), casDeTest));
		return transactions.execute(transaction -> {
			Dossier dossier = verrouiller(demande);
			RepriseDossier reprise = valable(reference);
			if (resultat == Resultat.AUCUNE_CORRESPONDANCE) {
				reprise.controlesFavorables();
				reprises.save(reprise);
				return ReponseReprise.poursuivre(null);
			}
			return correspondance(dossier, reprise, resultat);
		});
	}

	/** Même identité que le dossier : annulé par contrôle ; autre identité (même numéro de pièce) : inchangé. */
	private ReponseReprise correspondance(Dossier dossier, RepriseDossier reprise, Resultat resultat) {
		ControlesRequete controles = new ControlesRequete(
				resultat == Resultat.CORRESPONDANCE_SANCTIONS ? ResultatControle.NOK : ResultatControle.OK,
				resultat == Resultat.CORRESPONDANCE_PEP ? ResultatControle.NOK : ResultatControle.OK);
		boolean annule = dossier.getStatut() == StatutDossier.EN_COURS_DE_VERIFICATION
				&& ControleDoublon.memeIdentite(dossier, reprise.getIdentite());
		if (annule) {
			dossier.enregistrerControles(controles.sanctions(), controles.pep(), OffsetDateTime.now(horloge));
			reprises.effacerCellesDuDossier(dossier.getId());
		} else {
			refuser(reprise, MotifRefus.SANCTIONS);
		}
		return new ReponseReprise(PartenaireIdentification.ANNULER, null,
				annule ? Refus.OUVERTURE_ANNULEE.message() : NON_ABOUTIE, controles, annule, null);
	}

	/** code : pièce de test du bouchon. */
	public ReponseReprise verifierPiece(String reference, String code) {
		RepriseDossier demande = valable(reference);
		exiger(demande.isControlesOk());
		Reponse reponse = partenaire.verifierPiece(reference, demande.getIdentite(), code);
		return transactions.execute(transaction -> {
			RepriseDossier reprise = valable(reference);
			if (PartenaireIdentification.POURSUIVRE.equals(reponse.suite())) {
				reprise.pieceValidee();
				reprises.save(reprise);
				return ReponseReprise.poursuivre(null);
			}
			return nonValidee(reprise, reponse, MotifRefus.PIECE);
		});
	}

	/** code : selfie de test du bouchon ; vide : selfie enregistré depuis /test/presence. */
	public ReponseReprise verifierSelfie(String reference, String code) {
		RepriseDossier demande = valable(reference);
		exiger(demande.isPieceOk());
		Reponse reponse = partenaire.verifierSelfie(reference, code);
		return transactions.execute(transaction -> {
			Dossier dossier = verrouiller(demande);
			RepriseDossier reprise = valable(reference);
			return PartenaireIdentification.POURSUIVRE.equals(reponse.suite())
					? ReponseReprise.poursuivre(appliquer(dossier, reprise))
					: nonValidee(reprise, reponse, MotifRefus.SELFIE);
		});
	}

	/**
	 * Pièce et selfie validés : la saisie remplace celle du dossier, l'ancien code n'est plus accepté, et les autres
	 * reprises ne sont plus valables. Le dossier prend la référence de la reprise : un écran resté ouvert avec
	 * l'ancienne ne peut plus agir dessus. Une convention déjà signée garde l'identité signée.
	 */
	private EtapeReprise appliquer(Dossier dossier, RepriseDossier reprise) {
		OffsetDateTime maintenant = OffsetDateTime.now(horloge);
		IdentiteRequete identite = reprise.getIdentite();
		doublons.refuserSiConnue(dossier.getReference(), identite, maintenant);
		dossier.changerReference(reprise.getReference());
		EtapeReprise etape = EtapeReprise.OUVERTURE;
		if (dossier.getStatut() == StatutDossier.EN_COURS_DE_VERIFICATION) {
			boolean questionsAJour = signatures.signatureEnCours(dossier.getId())
					&& dossier.getPaysAdresse().equals(identite.paysAdresse())
					&& dossier.getNationalite() == identite.nationalite();
			dossier.renseignerIdentite(identite, maintenant);
			dossier.enregistrerControles(ResultatControle.OK, ResultatControle.OK, maintenant);
			signatures.invaliderCode(dossier.getId());
			etape = questionsAJour ? EtapeReprise.SIGNATURE : EtapeReprise.QUESTIONS;
		}
		dossiers.save(dossier);
		reprises.effacerCellesDuDossier(dossier.getId());
		return etape;
	}

	private ReponseReprise nonValidee(RepriseDossier reprise, Reponse reponse, MotifRefus motif) {
		boolean refusee = PartenaireIdentification.ANNULER.equals(reponse.suite());
		if (refusee) {
			refuser(reprise, motif);
		}
		return new ReponseReprise(reponse.suite(), reponse.motif(), refusee ? NON_ABOUTIE : reponse.message(), null,
				false, null);
	}

	/** Le refus est noté sans donnée personnelle ; la reprise est effacée, le dossier ne change pas. */
	private void refuser(RepriseDossier reprise, MotifRefus motif) {
		journal.enregistrer(EvenementSecurite.dossier(EvenementSecurite.REPRISE_REFUSEE, motif.name(),
				OffsetDateTime.now(horloge)));
		reprises.effacer(reprise.getReference());
	}

	/** Une reprise jamais terminée est effacée au bout de 24 heures. */
	@Scheduled(fixedDelayString = "${app.dossiers.purge-reprises-ms:3600000}")
	@Transactional
	public int effacerLesAnciennes() {
		return reprises.effacerAvant(limite());
	}

	private Dossier verrouiller(RepriseDossier reprise) {
		return dossiers.verrouiller(reprise.getDossierId())
				.filter(dossier -> ControleDoublon.EN_COURS.contains(dossier.getStatut()))
				.orElseThrow(ReprisesDossier::plusValable);
	}

	private RepriseDossier valable(String reference) {
		return reprises.findByReferenceAndCreeeLeAfter(reference, limite())
				.orElseThrow(ReprisesDossier::plusValable);
	}

	private OffsetDateTime limite() {
		return OffsetDateTime.now(horloge).minus(VALIDITE);
	}

	private static void exiger(boolean etapePrecedente) {
		if (!etapePrecedente) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "étape précédente non validée");
		}
	}

	private static ResponseStatusException plusValable() {
		return new ResponseStatusException(HttpStatus.CONFLICT, PLUS_VALABLE);
	}

}
