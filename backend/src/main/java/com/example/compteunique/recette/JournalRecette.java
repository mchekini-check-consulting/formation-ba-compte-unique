package com.example.compteunique.recette;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;

/**
 * Outils de recette (PO, 30/11/2026) : journal de chaque modification faite depuis une page /test/... (date, valeur
 * avant, valeur après). Enregistré dans la transaction de la modification. Aucune donnée personnelle : une cliente y
 * est désignée par son identifiant masqué.
 */
@Service
@Loggable
public class JournalRecette {

	private static final int TEXTE_MAX = 300;

	private final ModificationRepository modifications;
	private final DateMetier dateMetier;

	public JournalRecette(ModificationRepository modifications, DateMetier dateMetier) {
		this.modifications = modifications;
		this.dateMetier = dateMetier;
	}

	@Transactional
	public void enregistrer(String page, String objet, Object avant, Object apres) {
		modifications.save(new Modification(dateMetier.maintenant().toOffsetDateTime(), page, objet, texte(avant),
				texte(apres)));
	}

	@Transactional(readOnly = true)
	public List<Modification> dernieres() {
		return modifications.findTop100ByOrderByIdDesc();
	}

	private static String texte(Object valeur) {
		if (valeur == null) {
			return null;
		}
		String texte = String.valueOf(valeur);
		return texte.length() <= TEXTE_MAX ? texte : texte.substring(0, TEXTE_MAX);
	}

}
