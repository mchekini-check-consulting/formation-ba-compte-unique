package com.example.compteunique.credit;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-369 : accepter et signer son offre de prêt (CU-368) par un code à 6 chiffres envoyé par SMS (CodesSms : valable
 * 5 minutes, nouveau code possible ; en test, affiché sur /test/sms). Au 3e code erroné, signature bloquée 30 minutes
 * (décision PO du 22/11/2026, comme les autres signatures). Seule une offre envoyée, non expirée et pas encore
 * acceptée peut être signée (CU-368 critère 3). Bon code : offre acceptée, date et heure enregistrées, copie « Offre
 * de prêt acceptée » dans « Mes documents ». Choix de la BA du 17/12/2026.
 */
@Service
@Loggable
public class SignatureOffrePret {

	static final Duration BLOCAGE = Duration.ofMinutes(30);

	static final String SANS_OFFRE = "Aucune offre de prêt à signer pour cette simulation.";
	static final String CODE_REQUIS = "Demandez un code pour signer.";
	static final String CODE_EXPIRE = "Code expiré, demandez-en un nouveau.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUEE = "Trois codes erronés : la signature est bloquée jusqu'à %s.";
	static final String TEXTE_SMS = "Hi-Tech Bank : votre code pour signer votre offre de prêt est %s. Il est valable 5 minutes.";
	static final String TITRE = "Offre de prêt acceptée";

	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);
	private static final DateTimeFormatter JOUR_HEURE = DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH:mm",
			Locale.FRENCH);

	private final CompteService comptes;
	private final DemandeCreditRepository demandes;
	private final OffrePretRepository offresEnregistrees;
	private final OffresPret offres;
	private final CodesSms codes;
	private final MesDocuments documents;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	@SuppressWarnings({ "java:S107", "PMD.ExcessiveParameterList" })
	public SignatureOffrePret(CompteService comptes, DemandeCreditRepository demandes,
			OffrePretRepository offresEnregistrees, OffresPret offres, CodesSms codes, MesDocuments documents,
			DateMetier dateMetier, Fonctionnalites fonctionnalites) {
		this.comptes = comptes;
		this.demandes = demandes;
		this.offresEnregistrees = offresEnregistrees;
		this.offres = offres;
		this.codes = codes;
		this.documents = documents;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	/** « Accepter et signer mon offre » ou « Recevoir un nouveau code » : code envoyé par SMS, hors blocage. */
	@Transactional
	public OffresPret.Offre envoyerCode(String jetonSession, long simulationId) {
		Compte compte = compteOuvert(jetonSession);
		OffrePret offre = offreASigner(compte, simulationId);
		OffsetDateTime maintenant = maintenant();
		refuserSiBloquee(offre, maintenant);
		offre.codeEnvoye(codes.envoyer(compte, TEXTE_SMS::formatted), maintenant);
		return offres.vue(offre);
	}

	/**
	 * « Signer » : bon code dans les 5 minutes, offre acceptée. Sinon le refus (code erroné, expiré, blocage) est
	 * enregistré et la cliente peut demander un nouveau code.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "offre de prêt acceptée", messageEchec = "signature de l'offre de prêt refusée")
	public OffresPret.Offre signer(String jetonSession, long simulationId, String code) {
		Compte compte = compteOuvert(jetonSession);
		Activite.cliente(compte.getCustomerId());
		OffrePret offre = offreASigner(compte, simulationId);
		OffsetDateTime maintenant = maintenant();
		refuserSiBloquee(offre, maintenant);
		if (offre.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		switch (CodesSms.controler(offre.getCodeHache(), offre.getCodeEnvoyeLe(), offre.getCodesFaux(), code,
				maintenant)) {
			case EXPIRE -> {
				offre.codeExpire();
				throw new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE);
			}
			case INCORRECT -> {
				offre.codeFaux();
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				offre.bloquer(maintenant, BLOCAGE);
				throw bloquee(offre);
			}
			case CORRECT -> {
				// suite ci-dessous
			}
		}
		offre.accepter(maintenant);
		documents.conserver(compte.getCustomerId(), new NouveauDocument(TypeDocument.OFFRE_PRET_ACCEPTEE, TITRE,
				OffrePretTexte.VERSION, copieSignee(offre), maintenant, null));
		return offres.vue(offre);
	}

	/** Texte de l'offre envoyée, suivi de la mention de son acceptation. */
	static String copieSignee(OffrePret offre) {
		return OffrePretTexte.texte(offre) + "\nOffre acceptée et signée électroniquement par code SMS le "
				+ DateMetier.heureDeParis(offre.getAccepteeLe()).format(JOUR_HEURE)
				+ ". Le délai de rétractation de 14 jours calendaires court à partir de cette date.\n";
	}

	private Compte compteOuvert(String jetonSession) {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(SimulateurCredit.INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SimulateurCredit.INDISPONIBLE);
		}
		Compte compte = comptes.compteCourant(jetonSession);
		if (!compte.isActif()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DemandeCreditCliente.COMPTE_FERME);
		}
		return compte;
	}

	/** Offre de la demande de la cliente pour cette simulation, encore signable (envoyée, non expirée). */
	private OffrePret offreASigner(Compte compte, long simulationId) {
		OffrePret offre = demandes.findBySimulationIdAndCustomerId(simulationId, compte.getCustomerId())
				.flatMap(d -> offresEnregistrees.findByDemandeId(d.getId()))
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, SANS_OFFRE));
		offres.exigerValide(offre);
		return offre;
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private static void refuserSiBloquee(OffrePret offre, OffsetDateTime maintenant) {
		if (offre.estBloqueeSignature(maintenant)) {
			throw bloquee(offre);
		}
	}

	private static DemandeRefusee bloquee(OffrePret offre) {
		return new DemandeRefusee(HttpStatus.LOCKED,
				BLOQUEE.formatted(DateMetier.heureDeParis(offre.getBloqueeJusquAu()).format(HEURE)));
	}

}
