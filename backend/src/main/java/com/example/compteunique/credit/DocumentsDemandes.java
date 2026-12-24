package com.example.compteunique.credit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.CreditDeclare.TypeCredit;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.DossierImmobilier.OrigineApport;
import com.example.compteunique.credit.EpargneDeclaree.TypeEpargne;
import com.example.compteunique.credit.SituationDeclaree.Contrat;
import com.example.compteunique.credit.SituationDeclaree.Salaire;
import com.example.compteunique.credit.SituationsDeclarees.AJustifier;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.Loggable;

/** CU-604 : documents demandés pour un dossier, recalculés à chaque lecture d'après le projet et la situation. */
@Service
@Loggable
public class DocumentsDemandes {

	private static final Map<Contrat, String> CONTRATS = Map.of(Contrat.CDI, "CDI", Contrat.CDD, "CDD", Contrat.FONCTIONNAIRE,
			"fonctionnaire", Contrat.INTERIM, "intérim", Contrat.AUTRE, "autre contrat");
	private static final Map<TypeCredit, String> CREDITS = Map.of(TypeCredit.AUTO, "crédit auto", TypeCredit.IMMOBILIER,
			"prêt immobilier", TypeCredit.TRAVAUX, "crédit travaux", TypeCredit.PERSONNEL, "prêt personnel",
			TypeCredit.RENOUVELABLE, "crédit renouvelable", TypeCredit.ETUDIANT, "prêt étudiant", TypeCredit.AUTRE,
			"autre crédit");
	private static final Map<TypeEpargne, String> EPARGNES = Map.of(TypeEpargne.LIVRET, "livret",
			TypeEpargne.EPARGNE_LOGEMENT, "épargne logement", TypeEpargne.ASSURANCE_VIE, "assurance vie", TypeEpargne.PER, "PER",
			TypeEpargne.EPARGNE_SALARIALE, "épargne salariale", TypeEpargne.TITRES, "compte-titres", TypeEpargne.AUTRE,
			"autre épargne");

	private final SituationsDeclarees situations;
	private final DossierRepository ouvertures;
	private final DateMetier dateMetier;

	public DocumentsDemandes(SituationsDeclarees situations, DossierRepository ouvertures, DateMetier dateMetier) {
		this.situations = situations;
		this.ouvertures = ouvertures;
		this.dateMetier = dateMetier;
	}

	/** reference : numéro du salaire, du crédit ou de l'épargne ; 0 si le document est seul de son type. */
	record Demande(TypeDocument type, long reference, String titre, String aFournir) {

		Demande(TypeDocument type) {
			this(type, 0, type.titre, type.aFournir);
		}

	}

	List<Demande> lister(DossierImmobilier d, Compte compte) {
		List<Demande> liste = new ArrayList<>();
		ajouterSi(liste, pieceExpiree(compte), TypeDocument.PIECE_IDENTITE);
		ajouterSituation(liste, d, situations.aJustifier(d));
		ajouterApport(liste, d);
		ajouterLogement(liste, d);
		return liste;
	}

	private boolean pieceExpiree(Compte compte) {
		return ouvertures.findById(compte.getDossierId()).filter(o -> o.pieceExpireeLe(dateMetier.aujourdhui())).isPresent();
	}

	private static void ajouterSituation(List<Demande> liste, DossierImmobilier d, AJustifier s) {
		int rang = 1;
		for (Salaire salaire : s.salaires()) {
			liste.add(new Demande(TypeDocument.SALAIRE, salaire.numero(), "Bulletins de salaire : salaire " + rang + " ("
					+ CONTRATS.get(salaire.contrat()) + ")", TypeDocument.SALAIRE.aFournir));
			rang++;
		}
		ajouterSi(liste, s.independant(), TypeDocument.INDEPENDANT);
		ajouterSi(liste, s.pensionsRecues(), TypeDocument.PENSION_RECUE);
		ajouterSi(liste, s.loyersRecus(), TypeDocument.LOYERS_RECUS);
		ajouterSi(liste, s.pensionVersee(), TypeDocument.PENSION_VERSEE);
		ajouterSi(liste, true, TypeDocument.IMPOTS);
		ajouterSi(liste, !d.isAucunCompteAilleurs(), TypeDocument.RELEVES_BANCAIRES);
		for (CreditDeclare credit : s.credits()) {
			CreditDeclare.Contenu c = credit.getContenu();
			boolean renouvelable = c.type() == TypeCredit.RENOUVELABLE;
			liste.add(new Demande(TypeDocument.CREDIT, credit.getId(),
					(renouvelable ? "Relevé : " : "Tableau de remboursement : ") + CREDITS.get(c.type())
							+ (c.banque() == null ? "" : ", " + c.banque()),
					renouvelable ? "Le dernier relevé de ce crédit" : TypeDocument.CREDIT.aFournir));
		}
		for (EpargneDeclaree epargne : s.epargnes()) {
			liste.add(new Demande(TypeDocument.EPARGNE, epargne.getId(),
					"Relevé d'épargne : " + EPARGNES.get(epargne.getContenu().type()), TypeDocument.EPARGNE.aFournir));
		}
	}

	private static void ajouterApport(List<Demande> liste, DossierImmobilier d) {
		ajouterSi(liste, d.getOrigines().contains(OrigineApport.DONATION), TypeDocument.DONATION);
		ajouterSi(liste, d.getOrigines().contains(OrigineApport.VENTE), TypeDocument.VENTE);
		ajouterSi(liste, d.getOrigines().contains(OrigineApport.AUTRE), TypeDocument.AUTRE_APPORT);
	}

	/** « Je cherche » : l'offre est annoncée, à déposer plus tard ({@link DocumentsImmobiliers}). */
	private static void ajouterLogement(List<Demande> liste, DossierImmobilier d) {
		NatureBien nature = d.getBien().natureBien();
		if (d.getBien().avancement() == Avancement.SIGNE) {
			liste.add(promesse(nature));
		} else {
			ajouterSi(liste, true, TypeDocument.OFFRE);
		}
		ajouterSi(liste, d.getCout().travaux() != null && d.getCout().travaux().signum() > 0, TypeDocument.DEVIS);
		ajouterSi(liste, nature == NatureBien.ANCIEN, TypeDocument.DIAGNOSTIC);
		ajouterSi(liste, nature == NatureBien.CONSTRUCTION, TypeDocument.CONSTRUCTION);
	}

	private static Demande promesse(NatureBien nature) {
		if (nature == NatureBien.SUR_PLAN) {
			return new Demande(TypeDocument.PROMESSE, 0, "Contrat de réservation", "Le contrat de réservation signé");
		}
		return nature == NatureBien.NEUF
				? new Demande(TypeDocument.PROMESSE, 0, "Promesse de vente ou contrat de réservation",
						"La promesse de vente ou le contrat de réservation, signé")
				: new Demande(TypeDocument.PROMESSE);
	}

	private static void ajouterSi(List<Demande> liste, boolean demande, TypeDocument type) {
		if (demande) {
			liste.add(new Demande(type));
		}
	}

}
