package com.example.compteunique.rachat;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.conformite.Controle;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * AV-11 (CU-340) : crédit du compte courant et preuve du virement dans une même transaction, sous le verrou du paiement :
 * relancé ou lancé deux fois en même temps, il ne crédite qu'une fois.
 */
@Service
@Loggable
public class CreditRachats {

	static final String LIBELLE = "Rachat assurance vie";

	private final PaiementRepository paiements;
	private final DemandeRachatRepository demandes;
	private final CompteRepository comptes;
	private final MouvementRepository mouvements;
	private final AlertesEquipe alertes;
	private final DateMetier dateMetier;

	public CreditRachats(PaiementRepository paiements, DemandeRachatRepository demandes, CompteRepository comptes,
			MouvementRepository mouvements, AlertesEquipe alertes, DateMetier dateMetier) {
		this.paiements = paiements;
		this.demandes = demandes;
		this.comptes = comptes;
		this.mouvements = mouvements;
		this.alertes = alertes;
		this.dateMetier = dateMetier;
	}

	@Transactional(readOnly = true)
	public UUID cliente(Long paiementId) {
		return demandes.findById(paiements.findById(paiementId).orElseThrow().getRachatId()).orElseThrow()
				.getCustomerId();
	}

	/** Suite d'un paiement « à verser » selon le contrôle du gel des avoirs ; sans effet s'il ne l'est plus. */
	@Transactional
	@LogMetier(message = "rachat versé", messageEchec = "virement de rachat en échec")
	public void terminer(Long paiementId, Controle.Statut controle) {
		Paiement paiement = paiements.verrouiller(paiementId).orElseThrow();
		if (paiement.getStatut() != Paiement.Statut.A_VERSER) {
			Activite.sansLigne();
			return;
		}
		DemandeRachat demande = demandes.findById(paiement.getRachatId()).orElseThrow();
		Activite.cliente(demande.getCustomerId());
		Activite.contrat(demande.getNumeroContrat());
		Activite.montant(paiement.getNet());
		String details = " : contrat " + demande.getNumeroContrat() + ", " + paiement.getNet().toPlainString() + " €";
		switch (controle) {
			case VALIDE -> crediter(paiement, demande, details);
			case BLOQUE -> suspendre(paiement, Paiement.Statut.BLOQUE, "CONFORMITE_BLOQUE",
					"Virement d'un rachat bloqué par le contrôle du gel des avoirs" + details
							+ ". Il ne partira pas sans décision de l'équipe. Ne pas donner la raison à la cliente.");
			default -> suspendre(paiement, Paiement.Statut.A_REPRENDRE, "CONFORMITE_SANS_REPONSE",
					"Contrôle du gel des avoirs sans réponse, virement d'un rachat repris la nuit suivante" + details + ".");
		}
	}

	private void crediter(Paiement paiement, DemandeRachat demande, String details) {
		Compte compte = comptes.verrouiller(demande.getCompteCrediteId()).filter(Compte::isActif).orElse(null);
		if (compte == null) {
			suspendre(paiement, Paiement.Statut.ECHEC, "COMPTE_INACTIF",
					"Virement d'un rachat impossible (compte courant absent ou inactif)" + details
							+ ", à verser à la main.");
			return;
		}
		OffsetDateTime maintenant = dateMetier.maintenant().toOffsetDateTime();
		long centimes = paiement.getNet().movePointRight(2).longValueExact();
		compte.crediter(centimes, maintenant);
		mouvements.save(Mouvement.rachatEpargne(compte.getId(), centimes, LIBELLE, demande.getNumeroContrat(),
				maintenant));
		paiement.verser(maintenant);
	}

	private void suspendre(Paiement paiement, Paiement.Statut statut, String motif, String alerte) {
		paiement.suspendre(statut);
		Activite.refus("virement de rachat suspendu", motif);
		alertes.signaler(CalculPaiements.ORIGINE_ALERTE, alerte);
	}

}
