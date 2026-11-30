package com.example.compteunique.recette;

import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// Outils de recette (PO, 30/11/2026) : une modification faite depuis une page /test/..., en ajout seul.
@Entity
@Table(schema = "recette", name = "modification")
public class Modification {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private OffsetDateTime modifieeLe;

	private String page;

	private String objet;

	private String avant;

	private String apres;

	protected Modification() {
	}

	Modification(OffsetDateTime modifieeLe, String page, String objet, String avant, String apres) {
		this.modifieeLe = modifieeLe;
		this.page = page;
		this.objet = objet;
		this.avant = avant;
		this.apres = apres;
	}

	public OffsetDateTime getModifieeLe() {
		return modifieeLe;
	}

	public String getPage() {
		return page;
	}

	public String getObjet() {
		return objet;
	}

	public String getAvant() {
		return avant;
	}

	public String getApres() {
		return apres;
	}

}
