package com.example.compteunique.profil;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilClientService.Validation;
import com.example.compteunique.profil.SituationFiscaleDuProfil.Affichee;

/**
 * CU-570 : validation du questionnaire par la cliente connectée. Volontairement sans transaction : la situation fiscale
 * est d'abord lue seule ; si la base refuse cette lecture, la transaction du profil, ouverte ensuite, n'est pas touchée
 * et le profil est validé sans elle.
 */
@Service
@Loggable
public class ValidationProfil {

	private final CompteService comptes;
	private final SituationFiscaleDuProfil situation;
	private final ProfilClientService profils;

	public ValidationProfil(CompteService comptes, SituationFiscaleDuProfil situation, ProfilClientService profils) {
		this.comptes = comptes;
		this.situation = situation;
		this.profils = profils;
	}

	public Validation valider(String jetonSession, Reponses reponses, Boolean consentement, Affichee affichee) {
		UUID cliente = comptes.compteCourant(jetonSession).getCustomerId();
		return profils.valider(jetonSession, reponses, consentement, affichee, situation.etat(cliente));
	}

}
