package com.example.compteunique.simulateurav;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * CU-548 (AV-18) : limite de débit du simulateur public, par adresse IP et par minute (fenêtre fixe), en mémoire. Rien
 * n'est enregistré en base ni journalisé ; une adresse est oubliée dès que sa minute est passée.
 * <p>
 * L'adresse est celle que Spring lit (server.forward-headers-strategy: native) : X-Forwarded-For n'est cru que si la
 * demande arrive d'un relais du réseau interne (le gateway, seul à joindre le backend), et seule la dernière adresse
 * non interne de la chaîne est retenue : une adresse ajoutée par l'internaute lui-même est ignorée.
 * <p>
 * shortcut: compteur propre à chaque réplica (2 en preprod et prod, donc jusqu'à 2 × la limite) ; passer par un
 * compteur partagé si la limite doit être exacte.
 */
@Component
public class LimiteDeDebit {

	/** Au-delà, les adresses dont la minute est passée sont retirées (mémoire bornée). */
	static final int ADRESSES_MAX = 10_000;

	private record Compteur(long minute, int demandes) {
	}

	private final Map<String, Compteur> compteurs = new ConcurrentHashMap<>();
	private final int parMinute;

	LimiteDeDebit(@Value("${app.simulateur-av.limite-par-minute:60}") int parMinute) {
		this.parMinute = parMinute;
	}

	/** Vrai si l'adresse n'a pas dépassé la limite pendant la minute en cours (instant en millisecondes). */
	public boolean autoriser(String adresseIp, long instantMs) {
		long minute = instantMs / 60_000;
		if (compteurs.size() > ADRESSES_MAX) {
			compteurs.values().removeIf(c -> c.minute() < minute);
		}
		Compteur c = compteurs.merge(adresseIp == null ? "" : adresseIp, new Compteur(minute, 1),
				(avant, nouveau) -> avant.minute() == minute ? new Compteur(minute, avant.demandes() + 1) : nouveau);
		return c.demandes() <= parMinute;
	}

	int taille() {
		return compteurs.size();
	}

}
