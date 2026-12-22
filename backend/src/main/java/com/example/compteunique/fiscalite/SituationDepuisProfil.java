package com.example.compteunique.fiscalite;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.profil.SituationFiscaleDuProfil;

/**
 * CU-570 (PO 22/12/2026) : le plafond, l'année et la TMI validés dans le profil mettent à jour la situation fiscale. Sans
 * situation enregistrée, rien n'est ajouté : le dernier questionnaire s'applique déjà (décision B du 04/12/2026).
 */
@Loggable
@Service
public class SituationDepuisProfil implements SituationFiscaleDuProfil {

	static final String MESSAGE_CHANGEE = "Votre situation fiscale a changé depuis l'ouverture de cette page. Vérifiez les "
			+ "valeurs, puis validez à nouveau.";

	private static final Logger log = LoggerFactory.getLogger(SituationDepuisProfil.class);

	private final SituationFiscaleRepository situations;
	private final VersementPerRepository versements;
	private final DateMetier dateMetier;
	private final Fonctionnalites fonctionnalites;

	public SituationDepuisProfil(SituationFiscaleRepository situations, VersementPerRepository versements,
			DateMetier dateMetier, Fonctionnalites fonctionnalites) {
		this.situations = situations;
		this.versements = versements;
		this.dateMetier = dateMetier;
		this.fonctionnalites = fonctionnalites;
	}

	@Override
	public Etat etat(UUID cliente) {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(Fiscalite.INTERRUPTEUR))) {
			return Etat.DESACTIVEE;
		}
		try {
			situations.findByCustomerIdOrderBySaisieLeDescIdDesc(cliente);
			return Etat.LISIBLE;
		} catch (RuntimeException e) {
			MDC.put("layer", "service");
			MDC.put("err", e.getClass().getSimpleName());
			log.warn("situation fiscale illisible : profil validé sans elle");
			MDC.remove("err");
			MDC.remove("layer");
			return Etat.ILLISIBLE;
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean profilValide(UUID cliente, Reponses reponses, Affichee affichee) {
		versements.verrouillerCliente(cliente.toString());
		List<SituationFiscale> connues = situations.findByCustomerIdOrderBySaisieLeDescIdDesc(cliente);
		if (connues.isEmpty()) {
			return true;
		}
		SituationFiscale enVigueur = connues.get(0);
		boolean memePlafond = eurosEntiers(enVigueur.getPlafondEuros()) == reponses.plafondRetraiteEuros();
		if (memePlafond && enVigueur.getAnneePlafond() == reponses.plafondRetraiteAnnee()
				&& enVigueur.getTmi() == reponses.tmi()) {
			return true;
		}
		if (affichee == null) {
			return false;
		}
		if (!enVigueur.getId().equals(affichee.id())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, MESSAGE_CHANGEE);
		}
		// Plafond non modifié : les centimes, que le profil n'affiche pas, sont conservés.
		BigDecimal plafond = memePlafond ? enVigueur.getPlafondEuros() : BigDecimal.valueOf(reponses.plafondRetraiteEuros());
		situations.save(new SituationFiscale(cliente, plafond, reponses.plafondRetraiteAnnee(), reponses.tmi(),
				dateMetier.maintenant().toOffsetDateTime()));
		return true;
	}

	/** Plafond du profil : euros entiers, arrondi à l'euro inférieur (même règle à l'écran, profil.ts). */
	static long eurosEntiers(BigDecimal plafond) {
		return plafond.longValue();
	}

}
