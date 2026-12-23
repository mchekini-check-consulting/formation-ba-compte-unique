package com.example.compteunique.signature;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.example.compteunique.dossier.Categories.MotifAnnulation;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.dossier.SignatureEnCours;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.messagerie.Messagerie;

// CU-12 (US-07) : signature de la convention avec un code reçu par SMS (second facteur).
// L'écran appelle Docusign (ou son bouchon, CU-89) puis transmet ici l'enveloppe envoyée et le
// résultat de chaque saisie ; les règles (validité 5 minutes, une relance, 3 codes faux,
// statut du dossier) sont appliquées ici.
@Service
@Loggable
public class SignatureService implements SignatureEnCours {

	static final Duration VALIDITE_CODE = Duration.ofMinutes(5);
	static final int CODES_FAUX_MAX = 3;
	static final int RELANCES_MAX = 1;

	static final String MOTIF_CODE_EXPIRE = "Code expiré";
	static final String MOTIF_TENTATIVES = "3 tentatives dépassées";
	static final String MOTIF_ANNULATION = "Annulation demandée";

	// Code « signature valide » du bouchon Docusign (CU-89, bouchons-identite : DocusignService.CODE_VALIDE).
	static final String CODE_BOUCHON_DOCUSIGN = "111111";
	static final String TEXTE_SMS = "Hi-Tech Bank : votre code pour signer votre convention de compte est "
			+ CODE_BOUCHON_DOCUSIGN + ". Il est valable 5 minutes.";

	private final DossierRepository dossiers;
	private final SignatureConventionRepository signatures;
	private final ApplicationEventPublisher evenements;
	private final Messagerie messagerie;
	private final boolean smsDuBouchon;
	private final Clock horloge;

	@Autowired
	public SignatureService(DossierRepository dossiers, SignatureConventionRepository signatures,
			ApplicationEventPublisher evenements, Messagerie messagerie,
			@Value("${app.messages.capture}") boolean smsDuBouchon) {
		this(dossiers, signatures, evenements, messagerie, smsDuBouchon, Clock.systemDefaultZone());
	}

	SignatureService(DossierRepository dossiers, SignatureConventionRepository signatures,
			ApplicationEventPublisher evenements, Messagerie messagerie, boolean smsDuBouchon, Clock horloge) {
		this.dossiers = dossiers;
		this.signatures = signatures;
		this.evenements = evenements;
		this.messagerie = messagerie;
		this.smsDuBouchon = smsDuBouchon;
		this.horloge = horloge;
	}

	/** État de la signature, pour reprendre au même endroit après une fermeture de l'espace. */
	@Transactional(readOnly = true)
	public SignatureReponse etat(String reference) {
		Dossier dossier = dossier(reference);
		return signatures.findByDossierId(dossier.getId())
				.map(signature -> SignatureReponse.de(signature, dossier.getStatut()))
				.orElseGet(() -> SignatureReponse.aSigner(dossier.getStatut()));
	}

	@Override
	@Transactional(readOnly = true)
	public boolean signatureEnCours(Long dossierId) {
		return signatures.findByDossierId(dossierId).map(SignatureConvention::getStatutEnveloppe)
				.filter(s -> s == StatutEnveloppe.ENVOYEE || s == StatutEnveloppe.EXPIREE).isPresent();
	}

	@Override
	@Transactional
	public void invaliderCode(Long dossierId) {
		signatures.findByDossierId(dossierId).ifPresent(SignatureConvention::aRenvoyer);
	}

	/** Enveloppe envoyée par Docusign (code SMS envoyé) : première demande ou nouveau code après expiration. */
	@Transactional
	public SignatureReponse enveloppeEnvoyee(String reference, String enveloppeId) {
		if (enveloppeId == null || enveloppeId.isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "enveloppeId obligatoire");
		}
		Dossier dossier = dossierVerrouille(reference);
		if (!dossier.estPretASigner()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "convention non prête à signer");
		}
		OffsetDateTime maintenant = OffsetDateTime.now(horloge);
		dossier.actionCliente(maintenant);
		SignatureConvention signature = signatures.findByDossierId(dossier.getId()).orElse(null);
		if (signature == null) {
			signature = signatures.save(
					new SignatureConvention(dossier.getId(), enveloppeId, Convention.EMPREINTE, maintenant));
		} else if (signature.getStatutEnveloppe() == StatutEnveloppe.A_RENVOYER) {
			signature.renvoyer(enveloppeId, maintenant);
		} else if (signature.getStatutEnveloppe() == StatutEnveloppe.EXPIREE
				&& signature.getRelances() < RELANCES_MAX) {
			signature.relancer(enveloppeId, maintenant);
		} else {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "nouveau code impossible");
		}
		// Le vrai Docusign envoie lui-même le SMS. En test (MESSAGES_CAPTURE), le bouchon n'envoie rien : le code qu'il
		// accepte est remis par la messagerie de test, lisible sur /test/sms comme pour le PER et l'assurance vie.
		if (smsDuBouchon) {
			messagerie.envoyerSms(dossier.getMobile(), TEXTE_SMS);
		}
		return SignatureReponse.de(signature, dossier.getStatut());
	}

	/** Résultat de la saisie du code (ou de l'annulation) transmis par l'écran. */
	@Transactional
	public SignatureReponse enregistrerResultat(String reference, ResultatSignature resultat) {
		if (resultat == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "resultat obligatoire");
		}
		Dossier dossier = dossierVerrouille(reference);
		SignatureConvention signature = signatures.findByDossierId(dossier.getId())
				.filter(s -> s.getStatutEnveloppe() == StatutEnveloppe.ENVOYEE
						|| resultat == ResultatSignature.ANNULATION_DEMANDEE
								&& s.getStatutEnveloppe() == StatutEnveloppe.EXPIREE)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "aucune signature en cours"));
		OffsetDateTime maintenant = OffsetDateTime.now(horloge);
		dossier.actionCliente(maintenant);
		if (resultat == ResultatSignature.ANNULATION_DEMANDEE) {
			annuler(signature, dossier, MOTIF_ANNULATION, maintenant);
		} else if (signature.getCodesFaux() >= CODES_FAUX_MAX) {
			annuler(signature, dossier, MOTIF_TENTATIVES, maintenant);
		} else if (resultat == ResultatSignature.CODE_EXPIRE
				|| maintenant.isAfter(signature.getCodeEnvoyeLe().plus(VALIDITE_CODE))) {
			codeExpire(signature, dossier, maintenant);
		} else if (resultat == ResultatSignature.CODE_FAUX) {
			signature.codeFaux();
		} else {
			signature.signer(maintenant);
			dossier.conventionSignee(maintenant);
			evenements.publishEvent(new ConventionSigneeEvent(dossier.getId()));
		}
		return SignatureReponse.de(signature, dossier.getStatut());
	}

	/** Premier code expiré : un nouveau code peut être demandé ; code de la relance expiré : annulation. */
	private static void codeExpire(SignatureConvention signature, Dossier dossier, OffsetDateTime maintenant) {
		if (signature.getRelances() < RELANCES_MAX) {
			signature.codeExpire();
		} else {
			annuler(signature, dossier, MOTIF_CODE_EXPIRE, maintenant);
		}
	}

	// CU-9 : une annulation pendant la signature est une annulation par la cliente, qui ne bloque
	// pas une nouvelle ouverture.
	private static void annuler(SignatureConvention signature, Dossier dossier, String motif,
			OffsetDateTime maintenant) {
		signature.annuler(motif);
		MotifAnnulation motifDossier = switch (motif) {
			case MOTIF_CODE_EXPIRE -> MotifAnnulation.CODE_EXPIRE;
			case MOTIF_TENTATIVES -> MotifAnnulation.TROIS_TENTATIVES;
			default -> MotifAnnulation.DEMANDE_CLIENTE;
		};
		dossier.annuler(motifDossier, maintenant);
	}

	private Dossier dossier(String reference) {
		return dossiers.findByReference(reference).orElseThrow(SignatureService::dossierInconnu);
	}

	/** CU-573 : une reprise validée au même moment change la référence, et l'ancienne n'est alors plus acceptée. */
	private Dossier dossierVerrouille(String reference) {
		return dossiers.verrouillerParReference(reference).orElseThrow(SignatureService::dossierInconnu);
	}

	private static ResponseStatusException dossierInconnu() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "dossier inconnu");
	}

}
